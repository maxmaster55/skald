/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.llm

import android.os.Build
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.skald.core.log.logE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Generation on the GPU, which llama.cpp cannot do on this class of phone.
 *
 * Not a replacement for [LlamaJni] — GGUF stays where it is. This exists because
 * both of llama.cpp's GPU backends are closed to a Mali device and neither will
 * open: the Vulkan backend requires 1.2 against a GPU that reports 1.1 (upstream
 * issue #5198, closed as not planned), and the OpenCL backend calls exit(1) on
 * any vendor outside its Adreno/Intel allowlist. LiteRT-LM reaches the same GPU
 * through ordinary OpenCL with no such gate, and its native library carries an
 * order of magnitude more Mali-specific code than Adreno.
 *
 * Models are `.task` or `.litertlm` bundles rather than GGUF, so this engine is
 * chosen by the extension of the file the user picked.
 */
class LiteRtLmEngine(private val cacheDir: File) {

    /**
     * True when this device could run it at all.
     *
     * The published AAR ships arm64 and x86_64 only. On a 32-bit build the
     * native library is simply absent, and finding that out through an
     * UnsatisfiedLinkError halfway into a question is worse than never offering
     * the model.
     */
    val supported: Boolean
        get() = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()

    /**
     * Answers [prompt] with [modelFile], preferring the GPU.
     *
     * The engine is built and torn down per call, matching what the llama.cpp
     * path already does: a resident model is half a gigabyte or more, and a
     * background deep scan holding its own copy at the same time is where a
     * phone starts killing processes.
     */
    suspend fun generate(modelFile: File, prompt: String): Result<String> = runCatching {
        gpuAttempt(modelFile, prompt) ?: withContext(Dispatchers.IO) {
            run(modelFile, prompt, Backend.CPU())
        }
    }.onFailure { logE(TAG, "Generation failed: ${it.message}") }

    /**
     * The GPU attempt, or null if it failed or wedged.
     *
     * The timeout is not belt-and-braces. LiteRT-LM on Mali is documented to
     * hang mid-generation with no error and no completion — issue #2202's
     * fourth finding, a safety latch firing with zero chunks emitted and
     * neither callback fired. A synchronous sendMessage in that state simply
     * never returns, which is precisely the "asked a question, got nothing
     * back, nothing in the log" this hit. No exception is thrown, so no
     * catch clause can save it; only a clock can.
     *
     * ponytail: the wedged thread is abandoned rather than joined, because
     * there is nothing to interrupt — it is blocked inside JNI, where
     * cancellation does not reach. It goes away with the process. Revisit if
     * upstream ever makes the native call interruptible.
     */
    private suspend fun gpuAttempt(modelFile: File, prompt: String): String? = coroutineScope {
        val attempt = async(Dispatchers.IO + NonCancellable) {
            runCatching { run(modelFile, prompt, Backend.GPU()) }
        }
        val outcome = withTimeoutOrNull(GPU_TIMEOUT_MS) { attempt.await() }
        when {
            outcome == null -> {
                logE(TAG, "GPU backend produced nothing in ${GPU_TIMEOUT_MS}ms; falling back to CPU")
                null
            }
            outcome.isFailure -> {
                logE(TAG, "GPU backend failed, falling back to CPU: ${outcome.exceptionOrNull()?.message}")
                null
            }
            // An empty string counts as a failure: a wedged engine that does
            // return gives back nothing, and passing that up would surface as
            // a blank answer rather than a CPU retry.
            else -> outcome.getOrNull()?.takeIf { it.isNotBlank() }
        }
    }

    /**
     * Times one short generation on each backend, for the hardware report.
     *
     * Separate from [generate] because that one is built to *get an answer* —
     * it takes the GPU's result if it arrives and never learns what the CPU
     * would have cost. A comparison needs both numbers even when the first
     * backend worked.
     *
     * The GPU is given a shorter leash than generation gets. A user waiting on
     * an answer will accept ninety seconds of OpenCL kernel compilation once; a
     * user who tapped a test button will not, and a backend that needs that long
     * to say hello has already answered the question being asked of it.
     */
    suspend fun probe(modelFile: File): Map<com.skald.data.compute.Backend, Result<Double>> =
        withContext(Dispatchers.IO + NonCancellable) {
            listOf(
                com.skald.data.compute.Backend.GPU to Backend.GPU(),
                com.skald.data.compute.Backend.CPU to Backend.CPU()
            ).associate { (reported, backend) ->
                reported to runCatching {
                    val startedAt = System.nanoTime()
                    val answer = withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                        run(modelFile, PROBE_PROMPT, backend)
                    } ?: error("No output in ${PROBE_TIMEOUT_MS / 1000}s")
                    check(answer.isNotBlank()) { "Backend returned an empty answer" }
                    (System.nanoTime() - startedAt) / 1e6
                }
            }
        }

    private fun run(modelFile: File, prompt: String, backend: Backend): String {
        val engine = Engine(
            EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = backend,
                // The bundles are exported with a fixed KV cache size, named in
                // the filename as ekv1280. Leaving this unset lets the runtime
                // pick a prefill shape the model's own state cannot hold, which
                // it reports as "prefill work group size exceeds available state
                // entries" and then refuses to run at all.
                maxNumTokens = MAX_TOKENS,
                // Compiled kernels are cached here; without it every question
                // pays the full OpenCL compile again.
                cacheDir = cacheDir.absolutePath
            )
        )
        return engine.use {
            val startedAt = System.nanoTime()
            it.initialize()
            it.createConversation().use { conversation ->
                // Message.toString() is a debug rendering, not the reply. The
                // text lives in the Content.Text parts, and a reply can carry
                // more than one.
                val answer = conversation.sendMessage(prompt).contents.contents
                    .filterIsInstance<Content.Text>()
                    .joinToString("") { it.text }
                android.util.Log.i(
                    TAG,
                    "backend=$backend elapsed=%dms chars=%d"
                        .format((System.nanoTime() - startedAt) / 1_000_000, answer.length)
                )
                answer
            }
        }
    }

    private companion object {
        const val TAG = "SkaldLiteRtLm"

        /**
         * Generous, because the first GPU call compiles OpenCL kernels and that
         * alone can take ten seconds — but finite, because the failure mode
         * being guarded against is an infinite wait.
         */
        const val GPU_TIMEOUT_MS = 90_000L

        /** Matches the ekv1280 export the model catalogue offers. */
        const val MAX_TOKENS = 1280

        /** Short enough that the measurement is dominated by the backend, not the answer. */
        const val PROBE_PROMPT = "Reply with one word: hello."
        const val PROBE_TIMEOUT_MS = 45_000L
    }
}

/** The bundle formats LiteRT-LM loads, as opposed to llama.cpp's GGUF. */
fun File.isLiteRtLmModel(): Boolean =
    name.endsWith(".task", ignoreCase = true) || name.endsWith(".litertlm", ignoreCase = true)
