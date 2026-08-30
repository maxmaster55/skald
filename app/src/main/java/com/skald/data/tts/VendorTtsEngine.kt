/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import android.app.Application
import android.media.AudioAttributes
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import com.skald.domain.tts.TtsRequest
import com.skald.domain.tts.TtsVoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Vendor-specific TTS engines (Samsung, Google, Xiaomi, Huawei).
 *
 * Unlike the generic [AndroidSystemTtsEngine] which uses the system default engine,
 * this explicitly targets known vendor engines that may offer better quality or
 * hardware acceleration. The engine is created with a specific package name so it
 * bypasses the system picker and uses that vendor's implementation directly.
 *
 * Supported vendor engines:
 * - Samsung TTS: com.samsung.SMT
 * - Google TTS: com.google.android.tts
 * - Xiaomi TTS: com.mi.mivoice (or com.xiaomi.tts)
 * - Huawei TTS: com.huawei.tts
 *
 * To feed Skald's single PCM playback pipeline it renders each sentence to a
 * WAV with [TextToSpeech.synthesizeToFile] and reads the samples back, rather
 * than letting the system play audio through its own path. That keeps speed,
 * the sleep timer and sentence highlighting working identically for every
 * engine, at the cost of a whole-sentence render before playback.
 */
@Singleton
class VendorTtsEngine @Inject constructor(
    private val application: Application
) : TtsEngine() {

    override val model = VENDOR_TTS

    @Volatile
    private var tts: TextToSpeech? = null
    @Volatile
    private var availableVoices: List<Voice> = emptyList()

    @Volatile
    private var probedSampleRate: Int = DEFAULT_SAMPLE_RATE

    @Volatile
    private var defaultVoice: Voice? = null

    @Volatile
    private var voiceOverrideActive: Boolean = false

    private val silentRun = java.util.concurrent.atomic.AtomicInteger(0)

    private val engineLabel: String
        get() = runCatching { tts?.defaultEngine }.getOrNull() ?: "vendor TTS"

    private val cacheDir: File
        get() = File(application.cacheDir, "tts-vendor").apply { mkdirs() }

    override val sampleRate: Int get() = probedSampleRate

    override fun voices(): List<TtsVoice> = availableVoices.mapIndexed { index, voice ->
        TtsVoice(
            id = index,
            displayName = voice.name
                .removePrefix(voice.locale.toLanguageTag() + "-")
                .replace('-', ' ')
                .replaceFirstChar { it.uppercase() },
            language = voice.locale.toLanguageTag()
        )
    }

    /**
     * Detects which vendor TTS engine is available on the device.
     * Prefers Samsung > Google > Xiaomi > Huawei based on typical quality/acceleration.
     */
    private fun detectVendorEngine(): String? {
        val packageManager = application.packageManager
        val candidateEngines = listOf(
            "com.samsung.SMT" to "Samsung TTS",
            "com.google.android.tts" to "Google TTS",
            "com.mi.mivoice" to "Xiaomi MiVoice",
            "com.xiaomi.tts" to "Xiaomi TTS",
            "com.huawei.tts" to "Huawei TTS"
        )

        for ((packageName, label) in candidateEngines) {
            if (packageManager.resolveService(
                    android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
                        .setPackage(packageName),
                    0
                ) != null
            ) {
                Log.d(TAG, "Found vendor TTS: $label ($packageName)")
                return packageName
            }
        }
        Log.w(TAG, "No known vendor TTS engine found")
        return null
    }

    /** Package visibility is declared in AndroidManifest.xml's TTS query. */
    fun isAvailable(): Boolean = detectVendorEngine() != null

    override suspend fun onLoad(modelDir: File): Result<Unit> = runCatching {
        val vendorPackage = detectVendorEngine()
            ?: error("No vendor TTS engine available (Samsung, Google, Xiaomi, or Huawei)")

        val engine = awaitInit(vendorPackage)

        withContext(Dispatchers.IO) {
            availableVoices = runCatching {
                engine.voices
                    ?.filterNot { it.isNetworkConnectionRequired || it.features.orEmpty()
                        .contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
                    ?.sortedBy { it.name }
                    .orEmpty()
            }.getOrDefault(emptyList())

            runCatching {
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            }

            defaultVoice = runCatching { engine.voice }.getOrNull()
            voiceOverrideActive = false

            val hasDefaultLanguage = runCatching { engine.language != null }.getOrDefault(false)
            if (!hasDefaultLanguage && availableVoices.isEmpty()) {
                error(
                    "No voice data installed for vendor TTS ($vendorPackage) — " +
                        "install a voice in the device's text-to-speech settings"
                )
            }

            probedSampleRate = probeSampleRate(engine)
                ?: throw SystemTtsProducesNoAudio(vendorPackage)
        }
    }.onFailure {
        teardownConnection()
    }

    override suspend fun synthesize(
        request: TtsRequest,
        onAudio: (samples: FloatArray) -> Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val engine = tts ?: error("Vendor TTS is not loaded")
            if (request.text.isBlank()) return@runCatching

            if (request.voiceId > 0) {
                runCatching {
                    availableVoices.getOrNull(request.voiceId)?.let {
                        if (engine.setVoice(it) == TextToSpeech.SUCCESS) {
                            voiceOverrideActive = true
                        }
                    }
                }
            } else {
                voiceOverrideActive = false
                runCatching {
                    val want = defaultVoice ?: return@runCatching
                    if (runCatching { engine.voice }.getOrNull() != want) {
                        engine.voice = want
                    }
                }
            }

            engine.setSpeechRate(request.speed)
            engine.setPitch(request.pitch)

            val wav = File(cacheDir, "${UUID.randomUUID()}.wav")
            try {
                withTimeout(SYNTH_TIMEOUT_MS) { renderToFile(engine, request.text, wav) }
                var (samples, fileRate) = try {
                    readWavMono16(wav)
                } catch (badHeader: Exception) {
                    Log.e(TAG, "WAV parse failed (${badHeader.message}); retrying other synthesis API", badHeader)
                    wav.delete()
                    withTimeout(SYNTH_TIMEOUT_MS) {
                        renderToFile(engine, request.text, wav, forceFileApi = true)
                    }
                    try {
                        readWavMono16(wav)
                    } catch (stillBad: Exception) {
                        Log.e(TAG, "Retry also failed (${stillBad.message}); salvaging raw PCM")
                        val bytes = wav.readBytes()
                        logFileHead(wav)
                        if (bytes.size < 2 || bytes.size % 2 != 0) {
                            Log.e(TAG, "Unusable TTS output: ${bytes.size} bytes; skipping sentence")
                            FloatArray(0) to probedSampleRate
                        } else {
                            val out = FloatArray(bytes.size / 2)
                            var i = 0
                            var p = 0
                            while (i < out.size) {
                                out[i] = ((bytes[p].toInt() and 0xFF) or
                                    ((bytes[p + 1].toInt()) shl 8)).toShort() / 32768f
                                i++
                                p += 2
                            }
                            if (out.all { it == 0f }) {
                                Log.e(TAG, "Vendor TTS wrote silence; skipping sentence")
                                FloatArray(0) to probedSampleRate
                            } else {
                                out to probedSampleRate
                            }
                        }
                    }
                }

                if (fileRate != probedSampleRate && samples.isNotEmpty()) {
                    Log.d(TAG, "resampling $fileRate -> $probedSampleRate")
                    samples = resampleLinear(samples, fileRate, probedSampleRate)
                }
                Log.d(TAG, "synthesize ready bytes=${wav.length()} samples=${samples.size}")
                if (samples.isEmpty()) {
                    if (silentRun.incrementAndGet() >= MAX_SILENT_RUN) {
                        throw IllegalStateException(
                            "The vendor voice ($engineLabel) produced no audio for " +
                                "$MAX_SILENT_RUN sentences in a row. Pick another " +
                                "narration voice in AI & Voice settings."
                        )
                    }
                } else {
                    silentRun.set(0)
                }
                onAudio(samples)
                Unit
            } finally {
                wav.delete()
            }
        }.onFailure { error ->
            Log.e(TAG, "synthesize failed", error)
        }
    }

    override suspend fun onRelease() = teardownConnection()

    private suspend fun teardownConnection() = withContext(Dispatchers.Main) {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        availableVoices = emptyList()
        defaultVoice = null
        voiceOverrideActive = false
        probedSampleRate = DEFAULT_SAMPLE_RATE
    }

    private suspend fun awaitInit(vendorPackage: String): TextToSpeech {
        var engine: TextToSpeech? = null
        try {
            return withTimeout(INIT_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    engine = createTextToSpeechWithEngine(application, vendorPackage) { status ->
                        val created = engine
                        if (status == TextToSpeech.SUCCESS && created != null) {
                            tts = created
                            cont.resume(created)
                        } else {
                            runCatching { created?.shutdown() }
                            cont.resumeWithException(
                                IllegalStateException("Vendor TTS ($vendorPackage) unavailable (status $status)")
                            )
                        }
                    }
                    cont.invokeOnCancellation { runCatching { engine?.shutdown() } }
                }
            }
        } catch (timedOut: TimeoutCancellationException) {
            runCatching { engine?.shutdown() }
            throw IllegalStateException(
                "Vendor TTS ($vendorPackage) did not initialise within ${INIT_TIMEOUT_MS / 1000} s"
            )
        }
    }

    /** Creates TextToSpeech pinned to the detected engine package. */
    private fun createTextToSpeechWithEngine(
        context: Application,
        enginePackage: String,
        listener: TextToSpeech.OnInitListener
    ): TextToSpeech = TextToSpeech(context, listener, enginePackage)

    private suspend fun renderToFile(
        engine: TextToSpeech,
        text: String,
        file: File,
        forceFileApi: Boolean = false
    ) = suspendCancellableCoroutine { cont ->
        val id = UUID.randomUUID().toString()
        Log.d(TAG, "synthesizeToFile start id=$id chars=${text.length}")
        var pfd: ParcelFileDescriptor? = null

        val delivered = java.util.concurrent.atomic.AtomicBoolean(false)

        fun finish(block: () -> Unit) {
            runCatching { pfd?.close() }
            if (delivered.compareAndSet(false, true)) block()
        }

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                Log.d(TAG, "onStart expected=$id actual=$utteranceId")
            }
            override fun onDone(utteranceId: String?) {
                Log.d(TAG, "onDone expected=$id actual=$utteranceId bytes=${file.length()}")
                if ((utteranceId == id || utteranceId == null) && cont.isActive) {
                    finish {
                        if (!waitForFileToSettle(file)) {
                            Log.e(TAG, "onDone with no WAV; skipping sentence")
                        }
                        cont.resume(Unit)
                    }
                }
            }

            @Deprecated("Deprecated in Java", ReplaceWith(""))
            override fun onError(utteranceId: String?) {
                Log.e(TAG, "onError expected=$id actual=$utteranceId")
                if (cont.isActive) finish {
                    cont.resumeWithException(IllegalStateException("Vendor TTS failed"))
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                Log.e(TAG, "onError expected=$id actual=$utteranceId code=$errorCode")
                if (cont.isActive) finish {
                    cont.resumeWithException(
                        IllegalStateException("Vendor TTS failed ($errorCode)")
                    )
                }
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                Log.d(TAG, "onStop expected=$id actual=$utteranceId")
                if (cont.isActive) finish {
                    cont.resumeWithException(IllegalStateException("Vendor TTS was stopped"))
                }
            }
        })

        cont.invokeOnCancellation {
            runCatching { pfd?.close() }
            runCatching { engine.stop() }
        }

        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
        }
        var usesFileApi = false
        val result = synthesizeToFileCompat(
            engine,
            text,
            params,
            file,
            id,
            onDescriptor = { pfd = it },
            onFileApi = { usesFileApi = true },
            forceFileApi = forceFileApi
        )
        Log.d(TAG, "synthesizeToFile result=$result id=$id")
        if (result != TextToSpeech.SUCCESS && cont.isActive) {
            finish { cont.resumeWithException(IllegalStateException("synthesizeToFile refused")) }
        } else if (usesFileApi) {
            finish {
                if (!waitForFileToSettle(file)) {
                    Log.e(TAG, "file-API completion with no WAV; skipping sentence")
                }
                cont.resume(Unit)
            }
        }
    }

    private fun synthesizeToFileCompat(
        engine: TextToSpeech,
        text: String,
        params: Bundle,
        file: File,
        id: String,
        onDescriptor: (ParcelFileDescriptor) -> Unit,
        onFileApi: () -> Unit,
        forceFileApi: Boolean = false
    ): Int {
        val pfdSignature = arrayOf(
            CharSequence::class.java,
            Bundle::class.java,
            ParcelFileDescriptor::class.java,
            String::class.java
        )
        val pfdMethod = if (forceFileApi) null else TextToSpeech::class.java.methods.firstOrNull {
            it.name == "synthesizeToFile" && it.parameterTypes.contentEquals(pfdSignature)
        }
        if (pfdMethod != null) {
            val descriptor = ParcelFileDescriptor.open(
                file,
                ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_READ_WRITE or
                    ParcelFileDescriptor.MODE_TRUNCATE
            )
            onDescriptor(descriptor)
            Log.d(TAG, "using ParcelFileDescriptor synthesis API")
            return pfdMethod.invoke(engine, text, params, descriptor, id) as Int
        }

        val fileMethod = TextToSpeech::class.java.methods.firstOrNull {
            it.name == "synthesizeToFile" && it.parameterTypes.contentEquals(
                arrayOf(
                    CharSequence::class.java,
                    Bundle::class.java,
                    File::class.java,
                    String::class.java
                )
            )
        } ?: error("Vendor TTS exposes no synthesizeToFile API")
        onFileApi()
        Log.d(TAG, "using File synthesis API (ParcelFileDescriptor unavailable)")
        return fileMethod.invoke(engine, text, params, file, id) as Int
    }

    private fun waitForFileToSettle(file: File): Boolean {
        val deadline = android.os.SystemClock.uptimeMillis() + FILE_SETTLE_TIMEOUT_MS
        var previous = -1L
        var stableReads = 0
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            val length = file.length()
            if (length > WAV_HEADER_BYTES && length == previous) {
                stableReads++
                if (stableReads >= FILE_STABLE_READS) return true
            } else {
                stableReads = 0
            }
            previous = length
            try {
                Thread.sleep(FILE_SETTLE_POLL_MS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        return file.length() > WAV_HEADER_BYTES
    }

    private fun logFileHead(file: File) {
        runCatching {
            val head = file.inputStream().use { input ->
                val buf = ByteArray(24)
                val n = input.read(buf)
                buf.copyOf(n.coerceAtLeast(0))
            }
            Log.e(TAG, "TTS output head (${file.length()}B): " +
                head.joinToString(" ") { "%02X".format(it) })
        }
    }

    private fun resampleLinear(input: FloatArray, from: Int, to: Int): FloatArray {
        if (from <= 0 || to <= 0 || from == to || input.isEmpty()) return input
        val ratio = from.toDouble() / to.toDouble()
        val outLength = (input.size / ratio).toInt().coerceAtLeast(1)
        val out = FloatArray(outLength)
        var position = 0.0
        for (i in out.indices) {
            val index = position.toInt()
            val frac = position - index
            val a = input[index.coerceAtMost(input.lastIndex)]
            val b = input[(index + 1).coerceAtMost(input.lastIndex)]
            out[i] = (a + (b - a) * frac).toFloat()
            position += ratio
        }
        return out
    }

    private suspend fun probeSampleRate(engine: TextToSpeech): Int? = runCatching {
        val probe = File(cacheDir, "probe.wav")
        try {
            renderToFile(engine, PROBE_TEXT, probe)
            val (samples, rate) = readWavMono16(probe)
            if (samples.none { it != 0f }) null else rate
        } finally {
            probe.delete()
        }
    }.getOrElse { error ->
        Log.w(TAG, "Sample-rate probe failed (${error.message}); assuming default")
        DEFAULT_SAMPLE_RATE
    }

    private fun readWavMono16(file: File): Pair<FloatArray, Int> {
        val bytes = file.readBytes()
        require(bytes.size > 44) { "WAV too short: ${bytes.size} bytes" }

        fun le16(offset: Int) = (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)
        fun le32(offset: Int) = (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

        require(String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WAVE") { "Not a RIFF/WAVE file" }

        var offset = 12
        var dataOffset = -1
        var dataLength = 0
        var foundData = false
        var fmtOffset = -1
        var fmtSize = 0
        var fmtRate = 0
        var fmtValid = false
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = le32(offset + 4)
            if (id == "fmt " && offset + 8 + 16 <= bytes.size) {
                val format = le16(offset + 8)
                val channels = le16(offset + 10)
                val candidateRate = le32(offset + 12)
                val byteRate = le32(offset + 16)
                val blockAlign = le16(offset + 20)
                val bits = le16(offset + 22)
                if (size in 16..40 && candidateRate in 8_000..192_000 &&
                    byteRate == candidateRate * 2 &&
                    format == 1 && channels == 1 && bits == 16 && blockAlign == 2 &&
                    offset + 8 + size <= bytes.size) {
                    fmtOffset = offset
                    fmtSize = size
                    fmtRate = candidateRate
                    fmtValid = true
                }
            }
            if (id == "data") {
                dataOffset = offset + 8
                dataLength = if (size >= 0) {
                    size.coerceAtMost(bytes.size - dataOffset)
                } else {
                    bytes.size - dataOffset
                }
                foundData = true
                break
            }
            if (size < 0 || size > bytes.size - offset - 8) {
                offset += 4
                continue
            }
            offset += 8 + size + (size and 1)
        }

        if (!foundData && fmtValid) {
            val fallbackOffset = fmtOffset + 8 + fmtSize + 8
            val fallbackLength = bytes.size - fallbackOffset
            val maxSamples = fmtRate.toLong() * 60L * 10L
            if (fallbackOffset >= 0 && fallbackLength >= 2 && fallbackLength % 2 == 0 &&
                fallbackLength / 2 <= maxSamples) {
                dataOffset = fallbackOffset
                dataLength = fallbackLength
                foundData = true
            }
        }

        require(foundData && dataOffset >= 0 && dataOffset <= bytes.size) { "WAV data chunk missing" }
        val sampleCount = dataLength / 2
        val out = FloatArray(sampleCount)
        var i = 0
        var p = dataOffset
        while (i < sampleCount) {
            val s = le16(p).toShort()
            out[i] = s / 32768f
            i++
            p += 2
        }
        return out to (if (fmtValid) fmtRate else le32(24))
    }

    private companion object {
        const val TAG = "SkaldVendorTts"
        const val DEFAULT_SAMPLE_RATE = 24_000
        const val INIT_TIMEOUT_MS = 10_000L
        const val WAV_HEADER_BYTES = 44L
        const val FILE_SETTLE_POLL_MS = 20L
        const val FILE_STABLE_READS = 2
        const val MAX_SILENT_RUN = 3
        const val PROBE_TEXT = "a"
        const val FILE_SETTLE_TIMEOUT_MS = 2_000L
        const val SYNTH_TIMEOUT_MS = 20_000L

        val VENDOR_TTS = TtsModel(
            engineId = TtsEngineId.VENDOR,
            displayName = "Vendor voice",
            summary = "Samsung, Google, Xiaomi, or Huawei TTS. May use vendor hardware " +
                "acceleration; speed and quality are measured on this device.",
            installDirName = "",
            downloadUrl = "",
            downloadBytes = 0L,
            installedBytes = 0L,
            license = "Vendor",
            // Measured at runtime via TtsEngineProvider.probeSystemEngines()
            // and stored in preferences. Fallback to conservative estimate.
            realTimeFactor = 3.0f
        )
    }
}
