/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.llm

import android.app.Application
import com.skald.core.log.logE
import com.skald.data.tts.CharacterAnalyzerProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * General-purpose access to the language model the app already ships with.
 *
 * This is the same Qwen2.5 GGUF file the deep character scan downloads — the app
 * deliberately does not gain a second model for question answering. Half a
 * gigabyte is a lot to ask a reader to download once; asking twice for two
 * models that do the same kind of work would be indefensible on a phone.
 *
 * Calls are serialised behind a mutex because llama.cpp owns one native context
 * per handle, and two concurrent generations on it crash rather than queue. The
 * model is loaded on first use and can be [release]d to give the memory back.
 */
@Singleton
class OnDeviceLlm @Inject constructor(
    private val application: Application,
    private val analyzers: CharacterAnalyzerProvider,
    private val preferences: com.skald.data.tts.TtsPreferences
) {

    private val mutex = Mutex()

    /**
     * The GPU path, for models that are LiteRT-LM bundles rather than GGUF.
     * Built once because it only holds a cache directory; the heavy engine
     * inside it is created and freed per question.
     */
    private val liteRtLm by lazy { LiteRtLmEngine(application.cacheDir.resolve("litertlm")) }

    private var handle: Long = 0L

    /** False until the user has downloaded the model in AI settings. */
    fun isAvailable(): Boolean {
        val file = analyzers.qaModelFile
        if (!file.exists()) return false
        return if (file.isLiteRtLmModel()) liteRtLm.supported else LlamaJni.available
    }

    /**
     * Run [prompt] to completion, greedily: a question about the text of a novel
     * has a right answer, and sampling only invents variation where none is
     * wanted.
     */
    suspend fun generate(prompt: String): Result<String> =
        mutex.withLock {
            val modelFile = analyzers.qaModelFile
            // Routed on the file, not on a setting: a .task bundle is not
            // something llama.cpp can open at all, so this is a fact about the
            // download rather than a preference to honour.
            if (modelFile.isLiteRtLmModel()) {
                val answer = liteRtLm.generate(modelFile, prompt)
                if (answer.getOrNull()?.isNotBlank() == true) return@withLock answer

                // LiteRT bundles are picky about the device in ways that cannot
                // be predicted from the file — a wrong prefill shape refuses to
                // run on GPU and CPU alike. When one does, answering from the
                // GGUF model that is already on disk beats telling someone their
                // question failed while a working model sits next to it.
                val fallback = analyzers.modelFileFor(analyzers.selectedLlmModel)
                if (!LlamaJni.available || !fallback.exists()) return@withLock answer
                logE(TAG, "LiteRT-LM produced nothing; answering with ${fallback.name}")
                return@withLock runCatching {
                    val engine = ensureLoaded(fallback)
                    withContext(Dispatchers.IO) {
                        // chatPrompt left the text untemplated for LiteRT, which
                        // applies its own; llama.cpp does not, and raw text makes
                        // Qwen continue the passage instead of answering.
                        LlamaJni.nativeGenerate(engine, prompt.asChatML(), MAX_QA_TOKENS)
                            ?.toString(Charsets.UTF_8) ?: ""
                    }
                }.also { release() }
            }
            runCatching {
                val engine = ensureLoaded(modelFile)
                withContext(Dispatchers.IO) {
                    LlamaJni.nativeGenerate(engine, prompt, MAX_QA_TOKENS)
                        ?.toString(Charsets.UTF_8) ?: ""
                }
            }.onFailure { logE(TAG, "Generation failed: ${it.message}") }
                .also {
                    // Freed straight after answering, not held for the life of
                    // the process.
                    //
                    // Nothing was calling release(), so one "Ask AI" pinned the
                    // whole model — half a gigabyte for the 0.5B, over a gigabyte
                    // for the 1.5B — until the app died. A background deep scan
                    // then loaded its own second copy of the same file, and two
                    // resident copies is where a phone starts killing things.
                    // Reloading costs a second or two on the next question, which
                    // is cheap against that.
                    //
                    // ponytail: reload-per-question; add an idle timeout if
                    // rapid follow-up questions start feeling slow.
                    release()
                }
        }

    private suspend fun ensureLoaded(modelFile: File): Long = withContext(Dispatchers.IO) {
        synchronized(this@OnDeviceLlm) {
            if (handle != 0L) return@withContext handle
            val created = LlamaJni.nativeInit(
                modelPath = modelFile.absolutePath,
                nCtx = N_CTX,
                nGpuLayers = gpuLayers(),
                nThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
                seed = 0
            )
            if (created == 0L) throw IllegalStateException("llama.cpp failed to load model")
            handle = created
            created
        }
    }

    /** Layers to offload; zero is CPU-only, which is what the setting toggles. */
    private fun gpuLayers(): Int {
        val wanted = runCatching { runBlocking { preferences.gpuAcceleration.first() } }
            .getOrDefault(true)
        val accelerators = LlamaJni.workingAccelerators()
        // Offloading to a device that registered but cannot allocate is what
        // segfaults the process, so the probe is the authority here — the
        // setting can only turn acceleration off, never force it on.
        // ggml's OpenCL backend at ggml-opencl.cpp:24466 calls exit(1) for any
        // GPU family that is neither Adreno nor Intel; the vendor kernels for
        // Adreno/Qualcomm are opt-in and the Intel path uses sub-group attributes
        // Mali's compiler rejects. Guard by checking the device name so nGpuLayers
        // is never 99 on a family that would trigger process exit.
        val hasSupportedDevice = accelerators.any { device ->
            device.name.contains("Adreno", ignoreCase = true) ||
                device.name.contains("Qualcomm", ignoreCase = true) ||
                device.name.contains("Intel", ignoreCase = true)
        }
        return if (wanted && accelerators.isNotEmpty() && hasSupportedDevice) GPU_LAYERS else 0
    }

    /** Hands the model's native memory back. The next call reloads it. */
    fun release() {
        synchronized(this) {
            if (handle != 0L) {
                LlamaJni.nativeFree(handle)
                handle = 0L
            }
        }
    }

    /**
     * Wraps an instruction in Qwen's ChatML template.
     *
     * Not optional: fed raw text this model continues the passage instead of
     * following the instruction, which is the difference between an answer and
     * the novel being auto-completed at the user.
     */
    /** Wraps already-assembled plain text in Qwen's template. */
    private fun String.asChatML(): String =
        "<|im_start|>user\n$this<|im_end|>\n<|im_start|>assistant\n"

    fun chatPrompt(system: String, user: String): String {
        // LiteRT-LM applies the model's own chat template inside sendMessage.
        // Handing it pre-wrapped ChatML would nest one template inside another,
        // and the model answers the markup instead of the question.
        if (analyzers.qaModelFile.isLiteRtLmModel()) return "$system\n\n$user"
        return "<|im_start|>system\n$system<|im_end|>\n" +
            "<|im_start|>user\n$user<|im_end|>\n" +
            "<|im_start|>assistant\n"
    }

    private companion object {
        const val TAG = "OnDeviceLlm"

        /** Enough for a retrieved context of a few passages plus an answer. */
        /**
         * Room for four retrieved passages, the worked example and a full answer.
         *
         * At 2048 a question with long passages pushed the prompt near the limit,
         * and the native side returns nothing at all rather than truncating — an
         * empty result that reads to the user as "the AI does not know".
         */
        const val N_CTX = 4096
        const val MAX_QA_TOKENS = 512
        const val GPU_LAYERS = 99
    }
}