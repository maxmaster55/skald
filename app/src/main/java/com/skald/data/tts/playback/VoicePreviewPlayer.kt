/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.skald.data.tts.TtsEngineProvider
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plays one short, one-shot sample of a voice so the voice picker can offer a
 * "hear it before you pick it" button.
 *
 * Reuses the same engine instance live narration uses — engines are heavyweight
 * (native memory, hundreds of MB of weights) and single-caller, so this pauses
 * narration first, the same precaution [com.skald.data.audiobook.AudiobookGenerator]
 * takes before it renders.
 */
@Singleton
class VoicePreviewPlayer @Inject constructor(
    private val engines: TtsEngineProvider,
    private val narration: NarrationSession
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    private val _playingVoiceId = MutableStateFlow<Int?>(null)
    /** The voice currently synthesizing/playing a sample, or null when idle. */
    val playingVoiceId: StateFlow<Int?> = _playingVoiceId.asStateFlow()

    fun preview(engineId: TtsEngineId, voiceId: Int, sampleText: String) {
        val previous = job
        previous?.cancel()
        _playingVoiceId.value = voiceId
        job = scope.launch {
            // Wait for the old sample to release its track and engine lease;
            // otherwise rapid taps stack synth calls on the engine's native lock.
            previous?.join()
            narration.pause()
            val lease = engines.acquire(engineId).getOrNull()
            if (lease == null) {
                if (_playingVoiceId.value == voiceId) _playingVoiceId.value = null
                return@launch
            }
            val engine = lease.engine
            val track = createAudioTrack(engine.sampleRate)
            track.play()
            try {
                val request = TtsRequest(text = sampleText, voiceId = voiceId)
                engine.synthesize(request) { samples ->
                    if (!isActive) return@synthesize false
                    runCatching { track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING) }
                    isActive
                }
            } finally {
                runCatching {
                    track.stop()
                    track.release()
                }
                lease.close()
                if (_playingVoiceId.value == voiceId) _playingVoiceId.value = null
            }
        }
    }

    /** Stop a sample currently playing, if any. */
    fun stop() {
        job?.cancel()
        _playingVoiceId.value = null
    }

    private fun createAudioTrack(sampleRate: Int): AudioTrack {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        )
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuffer)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }
}
