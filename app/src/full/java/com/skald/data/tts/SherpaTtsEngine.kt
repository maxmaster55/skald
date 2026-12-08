/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsRequest
import com.skald.domain.tts.TtsVoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Shared plumbing for every engine that runs on sherpa-onnx.
 *
 * All of Skald's neural backends load weights from a directory, stream audio
 * through the same JNI callback, and expose speakers the same way. The only
 * real difference between them is how their model config is assembled, so that
 * is the single thing subclasses provide.
 */
abstract class SherpaTtsEngine : TtsEngine() {

    protected var tts: OfflineTts? = null
        private set

    private var voiceNames: List<String> = emptyList()

    /**
     * Inference threads, or [AUTO_THREADS] to pick automatically. Applied at
     * load time, so changing it later requires a reload.
     *
     * Exposed because the right value is device-specific: on big.LITTLE phones
     * piling threads onto the little cores costs more than it gains. Measured
     * on a Kirin 990, four threads beat both two and eight.
     */
    @Volatile
    var threadCount: Int = AUTO_THREADS

    /**
     * ONNX Runtime execution provider, applied at load time like [threadCount].
     *
     * The bundled native runtime has no accelerator attach path compiled in:
     * sherpa-onnx was built with the NNAPI provider guarded behind an API level
     * this AAR does not meet, so "nnapi" silently fell back to CPU — any number
     * reported under that label was CPU — and there is no GPU provider for
     * Android. "xnnpack" is the one genuinely functional alternative to plain
     * CPU in this build. The hardware test races the providers directly rather
     * than trusting what a provider string claims.
     */
    @Volatile
    var provider: String = PROVIDER_CPU

    /**
     * Provider that successfully created the current native session. This is
     * intentionally separate from [provider]: a requested NNAPI session can be
     * rejected by a vendor driver, in which case [onLoad] retries with CPU
     * and leaves this value as the truthful backend description.
     */
    @Volatile
    var activeProvider: String? = null
        private set

    /**
     * Serialises load, release and synthesis against the native handle.
     *
     * sherpa-onnx's OfflineTts owns native state with its own mutex, and freeing
     * it while another thread is inside synthesize() aborts the process with
     * "HandleUsingDestroyedMutex". That is reachable from ordinary use: changing
     * the execution provider in settings releases the engine to force a reload,
     * and the voice list on that same screen may still be loading it.
     */
    private val nativeLock = Mutex()

    override val sampleRate: Int
        get() = tts?.sampleRate() ?: FALLBACK_SAMPLE_RATE

    /** Build the backend-specific half of the config. */
    protected abstract fun buildModelConfig(
        modelDir: File,
        numThreads: Int
    ): OfflineTtsModelConfig

    /**
     * Text-normalisation rule files ("1995" to "nineteen ninety-five"), as a
     * comma-separated list of paths. Most models ship none.
     */
    protected open fun ruleFsts(modelDir: File): String = ""

    override fun voices(): List<TtsVoice> {
        val engine = tts ?: return emptyList()
        return List(engine.numSpeakers()) { index ->
            val name = voiceNames.getOrNull(index)
            TtsVoice(
                id = index,
                displayName = name ?: defaultVoiceName(index),
                language = languageOf(name)
            )
        }
    }

    override suspend fun onLoad(modelDir: File): Result<Unit> = withContext(Dispatchers.IO) {
        nativeLock.withLock {
            voiceNames = readVoiceNames(modelDir)
            val requested = provider

            fun createSession(): OfflineTts = OfflineTts(
                config = OfflineTtsConfig(
                    model = buildModelConfig(modelDir, synthesisThreads()),
                    ruleFsts = ruleFsts(modelDir),
                    // Skald feeds the engine a sentence at a time, so
                    // batching here would only delay the first audio.
                    maxNumSentences = 1
                )
            )

            runCatching {
                tts = createSession()
                activeProvider = requested
            }.recoverCatching { failure ->
                // ONNX Runtime can accept NNAPI during session setup and only
                // reject an operator while compiling the graph. Retry the same
                // model on CPU so a driver rejection never breaks speech.
                if (requested == PROVIDER_CPU) throw failure
                runCatching { tts?.release() }
                tts = null
                android.util.Log.w(
                    "SkaldTts",
                    "provider=$requested rejected ${model.displayName}; falling back to CPU: " +
                        failure.message
                )
                provider = PROVIDER_CPU
                tts = createSession()
                activeProvider = PROVIDER_CPU
                Unit
            }
        }
    }

    override suspend fun synthesize(
        request: TtsRequest,
        onAudio: (samples: FloatArray) -> Boolean
    ): Result<Unit> = withContext(Dispatchers.Default) {
        nativeLock.withLock {
        runCatching {
            val engine = tts ?: error("${model.displayName} is not loaded")
            if (request.text.isBlank()) return@runCatching

            // Deliberately an object expression, not a lambda. sherpa-onnx's JNI
            // resolves this by exact signature, `invoke([F)Ljava/lang/Integer;`,
            // and Kotlin's invokedynamic lambdas are desugared by D8 into
            // synthetic classes carrying only the erased `invoke(Object)Object`,
            // which makes the native side abort the process with
            // NoSuchMethodError rather than throw.
            // Samples produced, for the real-time factor below. Counted here
            // rather than timed around playback, because a live narration loop is
            // paced by the speaker and would measure the audio's own duration
            // whatever the hardware did.
            var producedSamples = 0L

            val callback = object : (FloatArray) -> Int {
                override fun invoke(samples: FloatArray): Int {
                    producedSamples += samples.size
                    // A non-1 return tells sherpa-onnx to stop generating, which
                    // is how a seek cancels the sentence still being rendered.
                    return if (onAudio(samples)) CONTINUE else STOP
                }
            }

            val startedAt = System.nanoTime()
            engine.generateWithCallback(
                text = request.text,
                sid = request.voiceId,
                speed = request.speed,
                callback = callback
            )

            // RTF below 1.0 means synthesis outruns playback. It is the only
            // number that says whether an execution provider actually helped —
            // "the NPU feels slow" is unanswerable without it.
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000.0
            val audioMs = if (sampleRate > 0) producedSamples * 1000.0 / sampleRate else 0.0
            if (audioMs > 0) {
                android.util.Log.i(
                    "SkaldTtsPerf",
                    "provider=${activeProvider ?: provider} requested=$provider " +
                        "rtf=%.3f synth=%.0fms audio=%.0fms chars=%d"
                        .format(elapsedMs / audioMs, elapsedMs, audioMs, request.text.length)
                )
            }
            Unit
            }
        }
    }

    override suspend fun onRelease() = withContext(Dispatchers.IO) {
        // Waits for any synthesis in flight rather than pulling the handle out
        // from under it.
        nativeLock.withLock {
            tts?.release()
            tts = null
            voiceNames = emptyList()
            activeProvider = null
        }
    }

    /** Human-readable name for speaker [index] when the model ships no manifest. */
    protected open fun defaultVoiceName(index: Int): String = "Voice ${index + 1}"

    /**
     * The int8 and float exports of a model use different filenames, so resolve
     * rather than hardcode. The smallest `.onnx` is the acoustic model; larger
     * companions such as a vocoder are named explicitly by the subclass.
     */
    protected fun resolveModelFile(modelDir: File, vararg preferred: String): File {
        preferred.forEach { name ->
            val candidate = modelDir.resolve(name)
            if (candidate.exists()) return candidate
        }
        return modelDir.listFiles { file -> file.extension == "onnx" }
            ?.minByOrNull { it.length() }
            ?: error("No .onnx model found in ${modelDir.absolutePath}")
    }

    /** Joins the model files that exist, skipping those this variant omits. */
    protected fun joinExisting(modelDir: File, names: List<String>): String = names
        .map { modelDir.resolve(it) }
        .filter { it.exists() }
        .joinToString(",") { it.absolutePath }

    protected fun optionalDir(modelDir: File, name: String): String =
        modelDir.resolve(name).takeIf { it.isDirectory }?.absolutePath.orEmpty()

    protected fun requireFile(modelDir: File, name: String): String {
        val file = modelDir.resolve(name)
        require(file.exists()) { "Missing model file: ${file.absolutePath}" }
        return file.absolutePath
    }

    /**
     * Optional `voices.txt` (one name per line, in speaker-index order) that the
     * installer may place alongside the weights.
     */
    private fun readVoiceNames(modelDir: File): List<String> {
        val file = modelDir.resolve("voices.txt")
        if (!file.exists()) return emptyList()
        return runCatching {
            file.readLines().map { it.trim() }.filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())
    }

    /**
     * Kokoro voice ids carry their locale as a prefix (`af_`/`am_` American,
     * `bf_`/`bm_` British, `zf_`/`zm_` Chinese). Other models ship one locale.
     */
    protected open fun languageOf(name: String?): String = when (name?.take(1)) {
        "b" -> "en-GB"
        "z" -> "zh-CN"
        "j" -> "ja-JP"
        "e" -> "es-ES"
        "f" -> "fr-FR"
        "h" -> "hi-IN"
        "i" -> "it-IT"
        "p" -> "pt-BR"
        else -> "en-US"
    }

    private fun synthesisThreads(): Int = when {
        threadCount > 0 -> threadCount
        else -> Runtime.getRuntime().availableProcessors().minus(2).coerceIn(1, 4)
    }

    companion object {
        const val PROVIDER_CPU = "cpu"
        const val PROVIDER_NNAPI = "nnapi"
        const val PROVIDER_XNNPACK = "xnnpack"
        const val AUTO_THREADS = 0

        private const val CONTINUE = 1
        private const val STOP = 0
        private const val FALLBACK_SAMPLE_RATE = 22_050
    }
}
