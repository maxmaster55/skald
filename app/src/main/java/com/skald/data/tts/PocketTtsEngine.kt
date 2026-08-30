/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsPocketModelConfig
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import com.skald.domain.tts.TtsRequest
import com.skald.domain.tts.TtsVoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pocket TTS — zero-shot voice cloning (1–2 s reference audio).
 *
 * Unlike every other engine, Pocket does not ship fixed speakers.
 * The "voice" is a user-supplied reference clip; the model clones its
 * timbre and prosody. Skald bundles the test_wavs/ clips from the
 * release (bria.wav etc.) as a few ready-made voices, and users can
 * pick any WAV on the device later.
 *
 * Model: sherpa-onnx-pocket-tts-int8-2026-01-26 (98 MB download)
 * Files: lm_flow.int8.onnx, lm_main.int8.onnx, encoder.onnx, decoder.int8.onnx,
 *        text_conditioner.onnx, vocab.json, token_scores.json, test_wavs/
 * API: requires GenerationConfig with referenceAudio, numSteps, extra(temperature/chunk_size)
 *      and OfflineTts.generateWithConfigAndCallback
 */
@Singleton
class PocketTtsEngine @Inject constructor(
    private val voiceStore: PocketVoiceStore
) : SherpaTtsEngine() {

    override val model = POCKET_TTS

    override fun buildModelConfig(modelDir: File, numThreads: Int) = OfflineTtsModelConfig(
        pocket = OfflineTtsPocketModelConfig(
            lmFlow = requireFile(modelDir, "lm_flow.int8.onnx"),
            lmMain = requireFile(modelDir, "lm_main.int8.onnx"),
            encoder = requireFile(modelDir, "encoder.onnx"),
            decoder = requireFile(modelDir, "decoder.int8.onnx"),
            textConditioner = requireFile(modelDir, "text_conditioner.onnx"),
            vocabJson = requireFile(modelDir, "vocab.json"),
            tokenScoresJson = requireFile(modelDir, "token_scores.json"),
        ),
        numThreads = numThreads,
        debug = false,
        provider = provider
    )

    override suspend fun synthesize(
        request: TtsRequest,
        onAudio: (samples: FloatArray) -> Boolean
    ): Result<Unit> = withContext(Dispatchers.Default) {
        nativeLock.withLock {
            runCatching {
                val engine = tts ?: error("${model.displayName} is not loaded")
                if (request.text.isBlank()) return@runCatching

                // Reference clip for this voice id (falls back to first test wav)
                val refClip = referenceClips.getOrNull(request.voiceId)
                    ?: referenceClips.firstOrNull()
                    ?: error("No reference audio available for Pocket TTS")
                val samples = refClip.samples
                val sampleRate = refClip.sampleRate

                val genConfig = GenerationConfig(
                    silenceScale = 0f,
                    speed = request.speed,
                    sid = 0,
                    referenceAudio = samples,
                    referenceSampleRate = sampleRate,
                    referenceText = "",
                    numSteps = 5,
                    extra = mapOf("temperature" to "0.7", "chunk_size" to "15")
                )

                var producedSamples = 0L
                val callback = object : (FloatArray) -> Int {
                    override fun invoke(samples: FloatArray): Int {
                        producedSamples += samples.size
                        return if (onAudio(samples)) CONTINUE else STOP
                    }
                }

                val startedAt = System.nanoTime()
                engine.generateWithConfigAndCallback(
                    text = request.text,
                    config = genConfig,
                    callback = callback
                )

                val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000.0
                val audioMs = if (sampleRate > 0) producedSamples * 1000.0 / sampleRate else 0.0
                if (audioMs > 0) {
                    android.util.Log.i(
                        "SkaldTtsPerf",
                        "provider=${sessionProvider ?: provider} requested=$provider " +
                            "rtf=%.3f synth=%.0fms audio=%.0fms chars=%d"
                                .format(elapsedMs / audioMs, elapsedMs, audioMs, request.text.length)
                    )
                }
            }
        }
    }

    override fun voices(): List<TtsVoice> {
        // Voices are the bundled test_wavs clips, one per speaker slot
        return referenceClips.mapIndexed { idx, clip ->
            TtsVoice(
                id = idx,
                displayName = clip.name,
                language = "en-US"
            )
        }
    }

    private data class ReferenceClip(val samples: FloatArray, val sampleRate: Int, val name: String)

    @Volatile
    private var referenceClips: List<ReferenceClip> = emptyList()

    private fun readReferenceClips(ttsDir: File): List<ReferenceClip> {
        val wavDir = File(ttsDir, "test_wavs")
        val bundled = wavDir.listFiles { it.extension.equals("wav", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?.mapNotNull { wav ->
                runCatching { WaveReader.read(wav.absolutePath) }
                    .onFailure {
                        android.util.Log.w(
                            "SkaldTts",
                            "Ignoring invalid Pocket reference ${wav.name}: ${it.message}"
                        )
                    }
                    .getOrNull()
                    ?.takeIf { it.samples.isNotEmpty() }
                    ?.let { ReferenceClip(it.samples, it.sampleRate, wav.nameWithoutExtension) }
            }
            ?: emptyList()
        val imported = voiceStore.list().mapNotNull { ref ->
            runCatching { WaveReader.read(ref.file.absolutePath) }
                .onFailure { android.util.Log.w("SkaldTts", "Ignoring invalid imported Pocket reference ${ref.file.name}: ${it.message}") }
                .getOrNull()
                ?.let { ReferenceClip(it.samples, it.sampleRate, ref.displayName) }
        }
        return bundled + imported
    }

    override suspend fun onLoad(modelDir: File): Result<Unit> {
        val clips = readReferenceClips(modelDir)
        if (clips.isEmpty()) {
            return Result.failure(
                IOException("Pocket TTS contains no valid reference WAV files")
            )
        }
        return super.onLoad(modelDir).onSuccess {
            referenceClips = clips
        }
    }

    override suspend fun onRelease() {
        super.onRelease()
        referenceClips = emptyList()
    }

    private companion object {
        val POCKET_TTS = TtsModel(
            engineId = TtsEngineId.POCKET,
            displayName = "Pocket TTS",
            summary = "Zero-shot voice cloning from a 1–2 s clip. Instant " +
                "speaker switch — just pick a new reference file.",
            installDirName = "sherpa-onnx-pocket-tts-int8-2026-01-26",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/" +
                "tts-models/sherpa-onnx-pocket-tts-int8-2026-01-26.tar.bz2",
            downloadBytes = 98_336_520L,
            installedBytes = 120_000_000L,
            license = "Apache-2.0",
            realTimeFactor = 0.15f
        )
    }
}

/** Tiny helper to read mono WAV into float array [-1, 1] at its native sample rate. */
internal class WaveReader(
    val samples: FloatArray,
    val sampleRate: Int
) {
    companion object {
        @Throws(IOException::class)
        fun read(path: String): WaveReader = read(File(path).readBytes())

        /** Parse RIFF/WAVE PCM or IEEE-float data and downmix channels to mono. */
        @Throws(IOException::class)
        internal fun read(bytes: ByteArray): WaveReader {
            if (bytes.size < 12 || ascii(bytes, 0) != "RIFF" || ascii(bytes, 8) != "WAVE") {
                throw IOException("Not a RIFF/WAVE file")
            }

            var format = 0
            var channels = 0
            var rate = 0
            var bits = 0
            var dataOffset = -1
            var dataSize = 0
            var offset = 12
            while (offset + 8 <= bytes.size) {
                val id = ascii(bytes, offset)
                val size = u32le(bytes, offset + 4)
                val body = offset + 8
                if (size < 0 || body + size > bytes.size) throw IOException("Truncated WAV chunk $id")
                when (id) {
                    "fmt " -> {
                        if (size < 16) throw IOException("Invalid fmt chunk")
                        format = u16le(bytes, body)
                        channels = u16le(bytes, body + 2)
                        rate = u32le(bytes, body + 4)
                        bits = u16le(bytes, body + 14)
                    }
                    "data" -> {
                        dataOffset = body
                        dataSize = size
                    }
                }
                offset = body + size + (size and 1)
            }

            if (format !in listOf(1, 3)) throw IOException("Unsupported WAV format $format")
            if (channels <= 0 || rate <= 0) throw IOException("Invalid WAV format metadata")
            if ((format == 1 && bits !in listOf(16, 24, 32)) || (format == 3 && bits != 32)) {
                throw IOException("Unsupported WAV sample format: format=$format bits=$bits")
            }
            if (dataOffset < 0) throw IOException("WAV data chunk not found")

            val bytesPerSample = bits / 8
            val bytesPerFrame = channels * bytesPerSample
            val frames = dataSize / bytesPerFrame
            val mono = FloatArray(frames)
            for (frame in 0 until frames) {
                var sum = 0f
                for (channel in 0 until channels) {
                    val sampleOffset = dataOffset + frame * bytesPerFrame + channel * bytesPerSample
                    sum += when (format) {
                        3 -> Float.fromBits(i32le(bytes, sampleOffset))
                        else -> pcm(bytes, sampleOffset, bits)
                    }
                }
                mono[frame] = (sum / channels).coerceIn(-1f, 1f)
            }
            return WaveReader(mono, rate)
        }

        private fun pcm(bytes: ByteArray, offset: Int, bits: Int): Float = when (bits) {
            16 -> i16le(bytes, offset) / 32768f
            24 -> {
                var value = (bytes[offset].toInt() and 0xff) or
                    ((bytes[offset + 1].toInt() and 0xff) shl 8) or
                    ((bytes[offset + 2].toInt() and 0xff) shl 16)
                if (value and 0x800000 != 0) value = value or -0x1000000
                value / 8388608f
            }
            32 -> i32le(bytes, offset) / 2147483648f
            else -> error("validated above")
        }

        private fun ascii(bytes: ByteArray, offset: Int): String =
            String(bytes, offset, 4, Charsets.US_ASCII)

        private fun u16le(bytes: ByteArray, offset: Int): Int =
            (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)

        private fun i16le(bytes: ByteArray, offset: Int): Short = u16le(bytes, offset).toShort()

        private fun u32le(bytes: ByteArray, offset: Int): Int = i32le(bytes, offset)

        private fun i32le(bytes: ByteArray, offset: Int): Int =
            (bytes[offset].toInt() and 0xff) or
                ((bytes[offset + 1].toInt() and 0xff) shl 8) or
                ((bytes[offset + 2].toInt() and 0xff) shl 16) or
                (bytes[offset + 3].toInt() shl 24)
    }
}
