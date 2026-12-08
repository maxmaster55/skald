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
     * The one resident engine, keyed by model path and backend.
     *
     * Building and initialising an Engine costs seconds, and it used to happen on
     * every question. It is now kept between questions and handed back by
     * [release], which [OnDeviceLlm] calls on the same idle timer (and under the
     * same mutex) that frees the llama.cpp handle — so the memory profile matches
     * the GGUF path: held for a conversation, returned when the reader goes quiet.
     *
     * Not thread-safe on its own: every caller holds OnDeviceLlm's mutex.
     */
    private var cached: Engine? = null
    private var cachedKey: String? = null

    /**
     * Models whose GPU attempt wedged. The abandoned thread is still inside JNI
     * on that engine, so the GPU is not tried again for them this process.
     */
    private val wedgedOnGpu = mutableSetOf<String>()

    /**
     * Answers [prompt] with [modelFile], preferring the GPU.
     */
    suspend fun generate(modelFile: File, prompt: String): Result<String> = runCatching {
        val gpuAnswer = if (modelFile.absolutePath in wedgedOnGpu) null else gpuAttempt(modelFile, prompt)
        gpuAnswer ?: withContext(Dispatchers.IO) {
            ask(engineFor(modelFile, Backend.CPU(), CPU), prompt, CPU)
        }
    }.onFailure {
        logE(TAG, "Generation failed: ${it.message}")
        // A failed engine may be half-initialised; never reuse it.
        release()
    }

    /** Closes the resident engine, if any. The next question builds a new one. */
    fun release() {
        val engine = cached
        cached = null
        cachedKey = null
        engine?.let { runCatching { it.close() } }
    }

    /** The cached engine for [modelFile] on [backend], building (and replacing) it if needed. */
    private fun engineFor(modelFile: File, backend: Backend, backendName: String): Engine {
        val key = keyOf(modelFile, backendName)
        cached?.let { if (cachedKey == key) return it }
        // One resident engine at most: a GPU and a CPU copy side by side doubles peak RAM.
        release()
        val engine = buildEngine(modelFile, backend)
        cached = engine
        cachedKey = key
        return engine
    }

    private fun keyOf(modelFile: File, backendName: String) = "${modelFile.absolutePath}|$backendName"

    private fun buildEngine(modelFile: File, backend: Backend): Engine {
        val engine = newEngine(modelFile, backend)
        try {
            engine.initialize()
        } catch (e: Throwable) {
            runCatching { engine.close() }
            throw e
        }
        return engine
    }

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
        val key = keyOf(modelFile, GPU)
        val reused = if (cachedKey == key) cached else null
        // Free whatever else is resident (a CPU copy) before building a GPU one,
        // and take the GPU engine out of the cache while the attempt runs: if it
        // wedges, its thread is still inside JNI on it and nothing may touch it again.
        if (reused == null) release()
        cached = null
        cachedKey = null
        val attempt = async(Dispatchers.IO + NonCancellable) {
            var engine: Engine? = reused
            try {
                val built = engine ?: buildEngine(modelFile, Backend.GPU()).also { engine = it }
                Result.success(built to ask(built, prompt, GPU))
            } catch (e: Throwable) {
                engine?.let { runCatching { it.close() } }
                Result.failure(e)
            }
        }
        val outcome = withTimeoutOrNull(GPU_TIMEOUT_MS) { attempt.await() }
        when {
            outcome == null -> {
                logE(TAG, "GPU backend produced nothing in ${GPU_TIMEOUT_MS}ms; falling back to CPU")
                // Abandoned with its thread, never closed (that would free memory
                // the wedged native call is using). Skip the GPU for this model
                // from now on rather than wedge, and leak, a second engine.
                wedgedOnGpu += modelFile.absolutePath
                null
            }
            outcome.isFailure -> {
                logE(TAG, "GPU backend failed, falling back to CPU: ${outcome.exceptionOrNull()?.message}")
                null
            }
            // An empty string counts as a failure: a wedged engine that does
            // return gives back nothing, and passing that up would surface as
            // a blank answer rather than a CPU retry.
            else -> {
                val (engine, answer) = outcome.getOrThrow()
                cached = engine
                cachedKey = key
                answer.takeIf { it.isNotBlank() }
            }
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

    /** One-shot engine for [probe], which must measure a cold build on each backend. */
    private fun run(modelFile: File, prompt: String, backend: Backend): String =
        newEngine(modelFile, backend).use {
            it.initialize()
            ask(it, prompt, backend.toString())
        }

    private fun ask(engine: Engine, prompt: String, backendName: String): String {
        val startedAt = System.nanoTime()
        return engine.createConversation().use { conversation ->
            // Message.toString() is a debug rendering, not the reply. The
            // text lives in the Content.Text parts, and a reply can carry
            // more than one.
            val answer = conversation.sendMessage(prompt).contents.contents
                .filterIsInstance<Content.Text>()
                .joinToString("") { it.text }
            android.util.Log.i(
                TAG,
                "backend=$backendName elapsed=%dms chars=%d"
                    .format((System.nanoTime() - startedAt) / 1_000_000, answer.length)
            )
            answer
        }
    }

    private fun newEngine(modelFile: File, backend: Backend): Engine =
        Engine(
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

    private companion object {
        const val TAG = "SkaldLiteRtLm"
        const val GPU = "GPU"
        const val CPU = "CPU"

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
