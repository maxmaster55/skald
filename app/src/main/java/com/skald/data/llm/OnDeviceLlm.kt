/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.llm

import android.app.Application
import com.skald.core.log.logD
import com.skald.core.log.logE
import com.skald.data.tts.CharacterAnalyzerProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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

    /** Owns the idle-release timer; nothing else runs here. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var idleRelease: Job? = null

    /**
     * The GPU path, for models that are LiteRT-LM bundles rather than GGUF.
     * Built once because it only holds a cache directory; the heavy engine
     * inside it is created and freed per question.
     */
    private val liteRtLm by lazy { LiteRtLmEngine(application.cacheDir.resolve("litertlm")) }

    private var handle: Long = 0L

    /** Absolute path [handle] was loaded from; null when nothing is loaded. */
    private var loadedPath: String? = null

    /**
     * True when the user's decision model is a GGUF llama.cpp can open. A LiteRT
     * bundle cannot expose logits, so it counts as unavailable rather than being
     * swapped for some other model behind the user's back.
     */
    fun isDecisionModelAvailable(): Boolean {
        val file = analyzers.decisionModelFile
        return file.exists() && !file.isLiteRtLmModel() && LlamaJni.available
    }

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
            // Inside the lock: the timer frees the handle under the same lock,
            // so cancelling here means it can never land between ensureLoaded()
            // and nativeGenerate() and hand the native side a freed pointer.
            idleRelease?.cancel()
            val startedAt = System.currentTimeMillis()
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
                }.also { scheduleIdleRelease() }
            }
            runCatching {
                val engine = ensureLoaded(modelFile)
                withContext(Dispatchers.IO) {
                    LlamaJni.nativeGenerate(engine, prompt, MAX_QA_TOKENS)
                        ?.toString(Charsets.UTF_8) ?: ""
                }
            }.onFailure { logE(TAG, "Generation failed: ${it.message}") }
                .also {
                    logD(TAG, "llm: generate took ${System.currentTimeMillis() - startedAt}ms")
                    scheduleIdleRelease()
                }
        }

    /**
     * One forward pass over an already-templated [prompt] that ends where the
     * answer starts; returns the next-token log-score of each of [labels].
     *
     * Uses the user's decision model ([CharacterAnalyzerProvider.decisionModelFile]).
     * LiteRT-LM cannot expose logits, so a LiteRT bundle there fails outright
     * instead of quietly deciding with a different model. Shares [generate]'s
     * mutex and idle timer; the native handle is swapped if the files differ.
     */
    suspend fun decide(prompt: String, labels: Array<String>): Result<FloatArray> =
        mutex.withLock {
            idleRelease?.cancel()
            val startedAt = System.currentTimeMillis()
            val modelFile = analyzers.decisionModelFile
            if (!LlamaJni.available || !modelFile.exists() || modelFile.isLiteRtLmModel()) {
                return@withLock Result.failure<FloatArray>(
                    IllegalStateException("no llama.cpp model available for decisions")
                )
            }
            // runCatching also swallows UnsatisfiedLinkError (LinkageError) from an
            // older libskald_llama.so without nativeDecide, turning it into failure.
            runCatching {
                val engine = ensureLoaded(modelFile)
                withContext(Dispatchers.IO) {
                    LlamaJni.nativeDecide(engine, prompt, labels)
                        ?: error("nativeDecide returned null")
                }
            }.onFailure { logE(TAG, "Decision failed: ${it.message}") }
                .also {
                    logD(TAG, "llm: decide took ${System.currentTimeMillis() - startedAt}ms")
                    scheduleIdleRelease()
                }
        }

    /**
     * Give the model back after [IDLE_RELEASE_MS] of no questions, rather than
     * the instant an answer lands.
     *
     * Freeing immediately made every question pay a fresh [LlamaJni.nativeInit]
     * — re-reading the GGUF and re-offloading its layers to the GPU — which on
     * a follow-up question is the single largest cost in the whole RAG path,
     * usually larger than retrieval and generation together. Holding it briefly
     * makes a conversation of several questions load the model once.
     *
     * The memory worry that motivated the eager free is still real (the 1.5B is
     * over a gigabyte, and a background deep scan loads its own copy), so this
     * only defers the free, never cancels it: go quiet and the memory comes
     * back on its own.
     *
     * Freed under [mutex] so it can never race a generation that is mid-flight;
     * [generate] cancels a pending timer before it loads anything.
     *
     * ponytail: idle timer only — wire this to onTrimMemory if the app starts
     * getting killed while a conversation is paused.
     */
    private fun scheduleIdleRelease() {
        idleRelease?.cancel()
        idleRelease = scope.launch {
            delay(IDLE_RELEASE_MS)
            mutex.withLock { release() }
        }
    }

    private suspend fun ensureLoaded(modelFile: File): Long = withContext(Dispatchers.IO) {
        // DataStore is asynchronous. Read it before entering the JVM monitor
        // instead of runBlocking while holding the model-load path.
        val layers = gpuLayers()
        synchronized(this@OnDeviceLlm) {
            // generate() (QA model) and decide() (decision model) can name
            // different files. Reusing the cached handle for the wrong one would
            // silently answer with the other model, so a different path frees the
            // old handle first. Callers hold [mutex], so nothing is mid-flight.
            if (handle != 0L) {
                if (loadedPath == modelFile.absolutePath) return@withContext handle
                LlamaJni.nativeFree(handle)
                handle = 0L
                loadedPath = null
            }
            val created = LlamaJni.nativeInit(
                modelPath = modelFile.absolutePath,
                nCtx = N_CTX,
                nGpuLayers = layers,
                nThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
                seed = 0
            )
            if (created == 0L) throw IllegalStateException("llama.cpp failed to load model")
            handle = created
            loadedPath = modelFile.absolutePath
            created
        }
    }

    /** Layers to offload; zero is CPU-only, which is what the setting toggles. */
    private suspend fun gpuLayers(): Int {
        val wanted = runCatching { preferences.gpuAcceleration.first() }
            .getOrDefault(true)
        val accelerators = LlamaJni.workingAccelerators()
        // Offloading to a device that registered but cannot allocate is what
        // segfaults the process, so the probe is the authority here — the
        // setting can only turn acceleration off, never force it on.
        //
        // There used to be a vendor allowlist below this: ggml's OpenCL backend
        // called exit(1) on any GPU family that was neither Adreno nor Intel, so
        // every Mali device had to be kept away from it by name. The bundled
        // backend drops an unsupported device with a warning instead (the
        // shipped libskald_llama.so carries "ggml_opencl: drop unsupported
        // device"), so the allowlist now only excludes hardware that works —
        // which is most of the phones running the models on the browser page.
        // workingAccelerators() actually allocates on the device, and that
        // remains the sole authority.
        return if (wanted && accelerators.isNotEmpty()) GPU_LAYERS else 0
    }

    /** Hands the model's native memory back. The next call reloads it. */
    fun release() {
        synchronized(this) {
            if (handle != 0L) {
                LlamaJni.nativeFree(handle)
                handle = 0L
            }
            loadedPath = null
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

        /**
         * The system prompt asks for one or two sentences, which is well under
         * a hundred tokens; generation normally stops at EOG long before this.
         * The cap only bounds the case where the model does not stop on its
         * own, and 512 made that failure cost several seconds of decoding that
         * nobody reads.
         */
        const val MAX_QA_TOKENS = 256
        const val GPU_LAYERS = 99

        /**
         * Long enough to cover reading an answer and typing a follow-up, short
         * enough that a reader who wandered off is not holding a gigabyte.
         */
        const val IDLE_RELEASE_MS = 90_000L
    }
}
