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
import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsRequest
import com.skald.domain.tts.narration.Speaker
import com.skald.domain.tts.narration.Utterance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the player is doing, for the UI and the notification. */
enum class NarrationStatus { IDLE, PREPARING, PLAYING, PAUSED, ENDED }

data class NarrationState(
    val status: NarrationStatus = NarrationStatus.IDLE,
    /** Index into the utterance list currently being spoken. */
    val index: Int = 0,
    val total: Int = 0,
    /** Who is speaking the current sentence, for highlighting and the cast UI. */
    val speaker: Speaker? = null,
    val text: String = ""
)

/**
 * Plays a list of [Utterance]s as continuous audio, synthesizing ahead of the
 * playhead so a book starts within a second or two and never stalls between
 * sentences.
 *
 * A single producer coroutine synthesizes sentences in order and writes their
 * PCM straight into an [AudioTrack] with a blocking write. The track's own
 * buffer is the lookahead: while it drains one sentence, the producer is already
 * rendering the next, and because every engine is several times faster than real
 * time the next sentence is ready long before the buffer empties. A blocking
 * write into a *paused* track is also what makes pause free — the producer simply
 * parks until playback resumes, with no separate pause plumbing.
 *
 * Which voice speaks each sentence is not this class's concern: [voiceSelector]
 * turns an utterance into a speaker id, which is where character voices and
 * gender-matched casting live. The player only plays.
 */
class NarrationPlayer(
    private val engine: TtsEngine,
    private val voiceSelector: (Utterance) -> Int,
    private val speed: () -> Float
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(NarrationState())
    val state: StateFlow<NarrationState> = _state.asStateFlow()

    private var utterances: List<Utterance> = emptyList()

    // Guarded by only ever being touched from [scope], which is single-threaded
    // in practice because each control call replaces the previous job.
    private var audioTrack: AudioTrack? = null
    private var playbackJob: Job? = null

    /** Load a playlist without starting playback. */
    fun setPlaylist(items: List<Utterance>, startIndex: Int = 0) {
        utterances = items
        val safeIndex = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        _state.update {
            NarrationState(
                status = NarrationStatus.IDLE,
                index = safeIndex,
                total = items.size,
                speaker = items.getOrNull(safeIndex)?.speaker,
                text = items.getOrNull(safeIndex)?.text.orEmpty()
            )
        }
    }

    fun play() {
        val current = _state.value
        if (utterances.isEmpty()) return
        if (current.status == NarrationStatus.PLAYING) return

        // Resume a paused track without re-synthesizing what is already buffered.
        if (current.status == NarrationStatus.PAUSED && playbackJob?.isActive == true) {
            audioTrack?.play()
            _state.update { it.copy(status = NarrationStatus.PLAYING) }
            return
        }
        startFrom(current.index)
    }

    fun pause() {
        if (_state.value.status != NarrationStatus.PLAYING) return
        audioTrack?.pause()
        _state.update { it.copy(status = NarrationStatus.PAUSED) }
    }

    fun togglePlayPause() {
        if (_state.value.status == NarrationStatus.PLAYING) pause() else play()
    }

    fun seekTo(index: Int) {
        if (utterances.isEmpty()) return
        startFrom(index.coerceIn(0, utterances.lastIndex))
    }

    fun next() = seekTo(_state.value.index + 1)
    fun previous() = seekTo(_state.value.index - 1)

    /** Re-synthesize from the current sentence, e.g. after a speed change. */
    fun restartCurrent() = startFrom(_state.value.index)

    fun stop() {
        scope.launch {
            teardownPlayback()
            _state.update { it.copy(status = NarrationStatus.IDLE) }
        }
    }

    fun release() {
        scope.launch { teardownPlayback() }
    }

    private fun startFrom(index: Int) {
        scope.launch {
            teardownPlayback()
            if (index !in utterances.indices) {
                _state.update { it.copy(status = NarrationStatus.ENDED) }
                return@launch
            }

            _state.update {
                it.copy(
                    status = NarrationStatus.PREPARING,
                    index = index,
                    speaker = utterances[index].speaker,
                    text = utterances[index].text
                )
            }

            val track = createAudioTrack(engine.sampleRate)
            audioTrack = track
            track.play()

            playbackJob = launch { renderFrom(index, track) }
        }
    }

    /**
     * Synthesize utterances from [startIndex] onward, writing PCM into [track].
     *
     * The visible index advances as each sentence *begins synthesizing*. With a
     * modest track buffer that leads the audible position by at most about one
     * sentence; frame-accurate highlighting would track the playback head
     * instead, and is a later refinement.
     */
    private suspend fun renderFrom(startIndex: Int, track: AudioTrack) {
        val job = requireNotNull(currentJob())
        for (i in startIndex until utterances.size) {
            if (!job.isActive) return
            val utterance = utterances[i]

            _state.update {
                it.copy(
                    status = NarrationStatus.PLAYING,
                    index = i,
                    speaker = utterance.speaker,
                    text = utterance.text
                )
            }

            val request = TtsRequest(
                text = utterance.text,
                voiceId = voiceSelector(utterance),
                speed = speed()
            )

            val result = engine.synthesize(request) { samples ->
                // Blocking write into (possibly paused) track — this is the
                // backpressure and the pause mechanism in one. Returning false
                // aborts a sentence the user has seeked past.
                if (!job.isActive) return@synthesize false
                track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                job.isActive
            }
            if (!job.isActive) return
            // A single sentence failing to synthesize (a flaky system engine, a
            // stray character) must not end the book — skip it and read on.
            // Cancellation, which is what a seek or stop looks like, is handled
            // by the job.isActive check above, not here.
        }

        if (job.isActive) _state.update { it.copy(status = NarrationStatus.ENDED) }
    }

    private suspend fun teardownPlayback() {
        playbackJob?.cancelAndJoin()
        playbackJob = null
        audioTrack?.let { track ->
            runCatching {
                track.pause()
                track.flush()
                track.release()
            }
        }
        audioTrack = null
    }

    private fun createAudioTrack(sampleRate: Int): AudioTrack {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        )
        // A few seconds of headroom: enough lookahead that the next sentence is
        // always ready, small enough that highlighting does not lead audio badly.
        val bufferBytes = (sampleRate * BYTES_PER_FLOAT * BUFFER_SECONDS)
            .coerceAtLeast(minBuffer)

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
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private suspend fun currentJob(): Job? = kotlin.coroutines.coroutineContext[Job]

    private companion object {
        const val BYTES_PER_FLOAT = 4
        const val BUFFER_SECONDS = 3
    }
}
