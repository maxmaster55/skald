/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import android.app.Application
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import com.skald.domain.tts.TtsRequest
import com.skald.domain.tts.TtsVoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The device's own text-to-speech engine — the zero-download tier.
 *
 * Unlike the neural engines this is not sherpa/ONNX at all; it wraps Android's
 * [TextToSpeech]. It exists because it needs no model download and works the
 * instant the app is installed, so someone can hear their book before deciding
 * whether a 23 MB voice is worth fetching. Quality is whatever engine the user
 * has installed (usually Google's), which is decent but not neural-flagship.
 *
 * To feed Skald's single PCM playback pipeline it renders each sentence to a
 * WAV with [TextToSpeech.synthesizeToFile] and reads the samples back, rather
 * than letting the system play audio through its own path. That keeps speed,
 * the sleep timer and sentence highlighting working identically for every
 * engine, at the cost of a whole-sentence render before playback — acceptable
 * for the fallback tier.
 */
@Singleton
class AndroidSystemTtsEngine @Inject constructor(
    private val application: Application
) : TtsEngine() {

    override val model = SYSTEM_TTS

    // Written on the TextToSpeech init callback (main thread) and on
    // release (main thread), but read from synthesize() on Dispatchers.IO —
    // without @Volatile the IO thread can observe a stale null/empty value
    // (a JMM visibility race), which is what made the device-voice tier
    // intermittently fail to play or throw "System TTS is not loaded".
    @Volatile
    private var tts: TextToSpeech? = null
    @Volatile
    private var availableVoices: List<Voice> = emptyList()

    // System engines vary their output rate, so it is probed once at load from
    // a real synthesis rather than assumed.
    @Volatile
    private var probedSampleRate: Int = DEFAULT_SAMPLE_RATE

    private val cacheDir: File
        get() = File(application.cacheDir, "tts-system").apply { mkdirs() }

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

    override suspend fun onLoad(modelDir: File): Result<Unit> = runCatching {
        val engine = awaitInit()

        // awaitInit() resumes on whatever thread TextToSpeech's init callback
        // ran on (the main thread), so hop back to IO before doing the file
        // I/O below (probing the sample rate renders and reads a WAV) — this
        // used to run on the main thread and could jank/ANR the first load.
        withContext(Dispatchers.IO) {
            // Prefer real Voice objects (each is a distinct speaker); fall back to
            // languages on engines that expose no voices. Sorted for a stable index,
            // since our voice ids are positions in this list.
            availableVoices = runCatching {
                engine.voices
                    ?.filterNot { it.isNetworkConnectionRequired || it.features.orEmpty()
                        .contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
                    ?.sortedBy { it.name }
                    .orEmpty()
            }.getOrDefault(emptyList())

            probedSampleRate = probeSampleRate(engine)
        }
    }

    override suspend fun synthesize(
        request: TtsRequest,
        onAudio: (samples: FloatArray) -> Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val engine = tts ?: error("System TTS is not loaded")
            if (request.text.isBlank()) return@runCatching

            // Some system engines (seen on Huawei HiAI) hang when handed an
            // explicit Voice, so only override for a non-default selection and
            // never let it break synthesis.
            if (request.voiceId > 0) {
                runCatching { availableVoices.getOrNull(request.voiceId)?.let { engine.voice = it } }
            }
            // Android's rate is a multiplier where 1.0 is normal, matching ours.
            engine.setSpeechRate(request.speed)
            // Same for pitch — this is the one engine of the three that can
            // actually shift it; see TtsRequest.pitch.
            engine.setPitch(request.pitch)

            val wav = File(cacheDir, "${UUID.randomUUID()}.wav")
            try {
                // A system engine that never reports completion must not hang
                // the whole book; bound each sentence generously.
                withTimeout(SYNTH_TIMEOUT_MS) { renderToFile(engine, request.text, wav) }
                val (samples, _) = readWavMono16(wav)
                onAudio(samples)
                Unit
            } finally {
                wav.delete()
            }
        }
    }

    override suspend fun onRelease() = withContext(Dispatchers.Main) {
        tts?.shutdown()
        tts = null
        availableVoices = emptyList()
    }

    /** Bring up [TextToSpeech], which reports readiness on a callback. */
    private suspend fun awaitInit(): TextToSpeech = suspendCancellableCoroutine { cont ->
        var engine: TextToSpeech? = null
        engine = TextToSpeech(application) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts = engine
                cont.resume(engine!!)
            } else {
                cont.resumeWithException(
                    IllegalStateException("System TTS unavailable (status $status)")
                )
            }
        }
        cont.invokeOnCancellation { engine?.shutdown() }
    }

    /**
     * Render [text] to [file], suspending until the utterance completes.
     *
     * The file descriptor is opened here, in Skald's own process, and handed to
     * the TTS engine — rather than passing a [File] path for the engine (a
     * separate, differently-privileged process) to open itself. On some devices
     * (Huawei's HiAI engine among them) letting the engine open an app-private
     * path fails mid-write with ClosedChannelException; owning the descriptor
     * sidesteps that entirely.
     */
    private suspend fun renderToFile(engine: TextToSpeech, text: String, file: File) =
        suspendCancellableCoroutine { cont ->
            val id = UUID.randomUUID().toString()
            val pfd = ParcelFileDescriptor.open(
                file,
                ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_READ_WRITE or
                    ParcelFileDescriptor.MODE_TRUNCATE
            )

            fun finish(block: () -> Unit) {
                runCatching { pfd.close() }
                block()
            }

            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == id && cont.isActive) finish { cont.resume(Unit) }
                }

                @Deprecated("Deprecated in Java", ReplaceWith(""))
                override fun onError(utteranceId: String?) {
                    if (cont.isActive) finish {
                        cont.resumeWithException(IllegalStateException("System TTS failed"))
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (cont.isActive) finish {
                        cont.resumeWithException(
                            IllegalStateException("System TTS failed ($errorCode)")
                        )
                    }
                }
            })

            cont.invokeOnCancellation { runCatching { pfd.close() } }

            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
            }
            val result = engine.synthesizeToFile(text, params, pfd, id)
            if (result != TextToSpeech.SUCCESS && cont.isActive) {
                finish { cont.resumeWithException(IllegalStateException("synthesizeToFile refused")) }
            }
        }

    private suspend fun probeSampleRate(engine: TextToSpeech): Int = runCatching {
        val probe = File(cacheDir, "probe.wav")
        try {
            renderToFile(engine, "a", probe)
            readWavMono16(probe).second
        } finally {
            probe.delete()
        }
    }.getOrDefault(DEFAULT_SAMPLE_RATE)

    /**
     * Reads a mono 16-bit PCM WAV into floats in -1..1, returning the samples
     * and the file's sample rate. System engines emit exactly this format.
     */
    private fun readWavMono16(file: File): Pair<FloatArray, Int> {
        val bytes = file.readBytes()
        require(bytes.size > 44) { "WAV too short: ${bytes.size} bytes" }

        fun le16(offset: Int) = (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)
        fun le32(offset: Int) = (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

        val rate = le32(24)

        // Walk the chunk list to find "data"; some engines insert a LIST/fact
        // chunk before it, so a fixed offset of 44 is not safe.
        var offset = 12
        var dataOffset = 44
        var dataLength = bytes.size - 44
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = le32(offset + 4)
            if (id == "data") {
                dataOffset = offset + 8
                dataLength = size.coerceAtMost(bytes.size - dataOffset)
                break
            }
            offset += 8 + size + (size and 1)
        }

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
        return out to rate
    }

    private companion object {
        const val DEFAULT_SAMPLE_RATE = 24_000
        const val SYNTH_TIMEOUT_MS = 20_000L

        val SYSTEM_TTS = TtsModel(
            engineId = TtsEngineId.SYSTEM,
            displayName = "Device voice",
            summary = "Your phone's built-in voice. No download, works instantly. " +
                "Quality depends on the TTS engine installed on your device.",
            installDirName = "",
            // Empty URL marks this as built-in: never downloaded, never deleted.
            downloadUrl = "",
            downloadBytes = 0L,
            installedBytes = 0L,
            license = "System",
            // Local synthesis-to-file is fast; the real cost is per-sentence
            // latency, not throughput. Comfortably ahead of playback.
            realTimeFactor = 0.5f
        )
    }
}
