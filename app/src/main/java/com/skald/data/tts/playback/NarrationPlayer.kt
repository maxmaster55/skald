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
import com.skald.domain.tts.narration.NarrationTone
import com.skald.domain.tts.narration.Utterance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    private val speed: () -> Float,
    private val pitch: () -> Float = { 1.0f },
    private val toneSelector: (Utterance) -> NarrationTone = { NarrationTone.NEUTRAL },
    /** What the engine is asked to say for an utterance (speech filter plugins); display text is untouched. */
    private val speechText: suspend (String) -> String = { it }
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(NarrationState())
    val state: StateFlow<NarrationState> = _state.asStateFlow()

    private var utterances: List<Utterance> = emptyList()

    // Guarded by only ever being touched from [scope], which is single-threaded
    // in practice because each control call replaces the previous job.
    private var audioTrack: AudioTrack? = null
    private var playbackJob: Job? = null
    private var positionJob: Job? = null

    /**
     * Serializes every control operation (play, pause, seek, stop). The scope
     * runs on the multi-threaded [Dispatchers.Default], so two overlapping
     * calls — a rapid seek-seek, a UI pause racing a MediaSession pause — used
     * to interleave mid-setup and leave two live tracks or a stale ticker.
     */
    private val controlMutex = Mutex()

    /**
     * Track-frame offset at which each utterance's audio begins, indexed by
     * utterance position. Written as synthesis streams each sentence, read by
     * the position loop to work out what is actually audible right now.
     *
     * Guarded by the same discipline as the other shared state: written from the
     * playback job before any of the utterance's samples are pushed into the
     * track, read from the position job after the playback head has reached it.
     * Because a sentence's audio is always written before the head can play it,
     * the read can only ever see a settled value.
     */
    @Volatile
    private var utteranceFrameOffsets: LongArray = LongArray(0)

    /**
     * Playback time already accounted for by tracks that have been torn down.
     *
     * [AudioTrack.getPlaybackHeadPosition] counts frames since *this* track was
     * created, and a seek or speed change builds a new one. Carrying the estimate
     * for everything before the current track keeps the reported position
     * continuous across those restarts instead of snapping back to zero.
     */
    @Volatile
    private var elapsedBeforeTrackMs: Long = 0L

    /** Load a playlist without starting playback. */
    fun setPlaylist(items: List<Utterance>, startIndex: Int = 0) {
        utterances = items
        utteranceFrameOffsets = LongArray(items.size) { -1L }
        val safeIndex = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        elapsedBeforeTrackMs = estimateMsUpTo(safeIndex)
        _state.update {
            NarrationState(
                status = NarrationStatus.IDLE,
                index = safeIndex,
                total = items.size,
                speaker = items.getOrNull(safeIndex)?.speaker,
                text = items.getOrNull(safeIndex)?.text.orEmpty(),
                positionMs = elapsedBeforeTrackMs,
                durationMs = estimateMsUpTo(items.size),
                speed = speed()
            )
        }
    }

    /**
     * Where a given sentence starts, in milliseconds.
     *
     * Speech runs at a fairly stable characters-per-second for a given speed, so
     * counting characters is a good enough clock for the parts of the book that
     * have not been synthesized yet — and it is the only clock available, since
     * nothing has been rendered to measure. Actual playback overrides it for the
     * stretch that really has been played.
     */
    private fun estimateMsUpTo(index: Int): Long {
        if (utterances.isEmpty()) return 0
        val chars = utterances.take(index.coerceIn(0, utterances.size))
            .sumOf { it.text.length.toLong() }
        val perSecond = CHARS_PER_SECOND * speed().coerceAtLeast(0.1f)
        return ((chars / perSecond) * 1000L).toLong()
    }

    /** Nearest sentence to a millisecond position, for seeking a progress bar. */
    fun indexForPositionMs(positionMs: Long): Int {
        if (utterances.isEmpty()) return 0
        val perSecond = CHARS_PER_SECOND * speed().coerceAtLeast(0.1f)
        val targetChars = (positionMs / 1000.0) * perSecond
        var running = 0.0
        utterances.forEachIndexed { index, utterance ->
            running += utterance.text.length
            if (running >= targetChars) return index
        }
        return utterances.lastIndex
    }

    fun play() {
        if (utterances.isEmpty()) return
        scope.launch { controlMutex.withLock { playLocked() } }
    }

    fun pause() {
        scope.launch { controlMutex.withLock { pauseLocked() } }
    }

    fun togglePlayPause() {
        scope.launch {
            controlMutex.withLock {
                if (_state.value.status == NarrationStatus.PLAYING) pauseLocked() else playLocked()
            }
        }
    }

    fun seekTo(index: Int) {
        if (utterances.isEmpty()) return
        val target = index.coerceIn(0, utterances.lastIndex)
        scope.launch { controlMutex.withLock { startFrom(target) } }
    }

    fun next() = seekTo(_state.value.index + 1)
    fun previous() = seekTo(_state.value.index - 1)

    /** Re-synthesize from the current audible sentence, e.g. after a speed change. */
    fun restartCurrent() {
        // Speed only ever reached the state on setPlaylist, so changing it
        // mid-book re-rendered the audio but left the UI showing the old
        // value — which read as "the speed control does nothing". Republish
        // it here, along with the duration estimate that depends on it.
        _state.update {
            it.copy(speed = speed(), durationMs = estimateMsUpTo(utterances.size))
        }
        // The synthesis index runs ahead of what is actually being heard (the
        // track buffer is a few seconds deep), so restarting from `index` would
        // skip the tail of the sentence the listener can still hear. Pick the
        // audible position instead when audio has started.
        val restartFrom = _state.value.audibleIndex.takeIf { it >= 0 } ?: _state.value.index
        scope.launch { controlMutex.withLock { startFrom(restartFrom) } }
    }

    fun stop() {
        scope.launch {
            controlMutex.withLock {
                teardownPlayback()
                _state.update { it.copy(status = NarrationStatus.IDLE) }
            }
        }
    }

    /** Synchronously stop playback and tear down resources. For use when the service is being destroyed. */
    fun stopImmediately() {
        // No mutex: called during service destruction when no other operations should be in flight
        positionJob?.cancel()
        positionJob = null
        audioTrack?.let { track ->
            runCatching { track.stop() }
            runCatching { track.release() }
        }
        audioTrack = null
        playbackJob?.cancel()
        playbackJob = null
        _state.update { it.copy(status = NarrationStatus.IDLE) }
    }

    fun release() {
        scope.launch {
            controlMutex.withLock { teardownPlayback() }
        }
    }

    /**
     * Tear down the track before an engine is released or replaced. Unlike
     * [release], this waits for an in-flight synthesis callback to finish, so
     * native model teardown cannot race the audio producer.
     */
    suspend fun releaseAndJoin() {
        controlMutex.withLock { teardownPlayback() }
    }

    /** Resume or start playback. Caller must hold [controlMutex]. */
    private suspend fun playLocked() {
        if (utterances.isEmpty()) return
        when (_state.value.status) {
            NarrationStatus.PLAYING -> Unit
            // Setup is in flight under this same mutex; tearing it down to
            // restart would loop for ever under repeated taps.
            NarrationStatus.PREPARING -> Unit
            NarrationStatus.PAUSED -> {
                val track = audioTrack
                if (playbackJob?.isActive == true && track != null) {
                    runCatching { track.play() }
                    _state.update { it.copy(status = NarrationStatus.PLAYING) }
                } else {
                    startFrom(_state.value.index)
                }
            }
            NarrationStatus.ENDED -> startFrom(0)
            else -> startFrom(_state.value.index)
        }
    }

    /** Silence playback. Caller must hold [controlMutex]. */
    private fun pauseLocked() {
        val status = _state.value.status
        // PREPARING counts too: the track already exists (setup ran under this
        // mutex), and leaving it running would speak the first sentence anyway.
        if (status != NarrationStatus.PLAYING && status != NarrationStatus.PREPARING) return
        audioTrack?.let { runCatching { it.pause() } }
        _state.update { it.copy(status = NarrationStatus.PAUSED) }
    }

    /** Tear down whatever is playing and rebuild from [index]. Caller must hold [controlMutex]. */
    private suspend fun startFrom(index: Int) {
        val resumePaused = _state.value.status == NarrationStatus.PAUSED
        teardownPlayback()
        if (index !in utterances.indices) {
            _state.update { it.copy(status = NarrationStatus.ENDED) }
            return
        }

        elapsedBeforeTrackMs = estimateMsUpTo(index)
        // A new track restarts the frame clock at zero, so forget every
        // offset recorded by the previous track.
        utteranceFrameOffsets.fill(-1L)
        _state.update {
            it.copy(
                status = if (resumePaused) NarrationStatus.PAUSED else NarrationStatus.PREPARING,
                index = index,
                speaker = utterances[index].speaker,
                text = utterances[index].text,
                positionMs = elapsedBeforeTrackMs,
                durationMs = estimateMsUpTo(utterances.size),
                speed = speed(),
                audibleIndex = -1
            )
        }

        val track = createAudioTrack(engine.sampleRate)
        audioTrack = track
        // A seek while paused must stay silent: leave the new track parked and
        // let the next play() resume it from the seek target.
        if (!resumePaused) track.play()

        playbackJob = scope.launch { renderFrom(index, track) }
        startPositionUpdates(track)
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
        var framesWritten = 0L
        for (i in startIndex until utterances.size) {
            if (!job.isActive) return
            val utterance = utterances[i]

            // Mark where this sentence's audio begins in the track *before* any
            // of it is written, so the position loop can identify what is audible.
            utteranceFrameOffsets[i] = framesWritten

            _state.update { current ->
                current.copy(
                    // Never wake a paused player from here: pause() may have
                    // silenced the track between sentences, and republishing
                    // PLAYING would flip the UI, the notification and the
                    // MediaSession back to "playing" while no audio moves —
                    // system UIs then advance their scrubber on their own.
                    status = if (current.status == NarrationStatus.PAUSED) current.status
                    else NarrationStatus.PLAYING
                    // Deliberately NO index/text here: synthesis runs ahead of
                    // the speaker (wildly so on engines with per-sentence retry
                    // latency), and this field is what the player displays as
                    // "now playing". The position loop below republishes it
                    // from the playback head, which is what the listener hears.
                )
            }

            val tone = toneSelector(utterance)
            val request = TtsRequest(
                text = speechText(utterance.text),
                voiceId = voiceSelector(utterance),
                speed = (speed() * tone.speedMultiplier).coerceIn(0.5f, 3f),
                pitch = (pitch() * tone.pitchMultiplier).coerceIn(0.5f, 2f)
            )

            // Most reported "narration just stops" cases are one transient
            // engine hiccup (thread contention, a momentary native error),
            // not a permanently broken sentence — retry a couple of times
            // before surfacing ERROR. AudioTrack failures are not retried,
            // because the track may already contain a prefix of the sentence.
            var result: Result<Unit>
            var attempt = 0
            while (true) {
                android.util.Log.i("SkaldPlay", "render i=$i attempt=$attempt voice=${request.voiceId} text=${utterance.text.take(30)}")
                var writeFailure: Throwable? = null
                result = engine.synthesize(request) { samples ->
                    // Blocking write into (possibly paused) track — this is the
                    // backpressure and the pause mechanism in one. Returning false
                    // aborts a sentence the user has seeked past.
                    if (!job.isActive) return@synthesize false
                    var offset = 0
                    while (offset < samples.size && job.isActive) {
                        val written = runCatching {
                            track.write(
                                samples,
                                offset,
                                samples.size - offset,
                                AudioTrack.WRITE_BLOCKING
                            )
                        }.getOrElse {
                            writeFailure = it
                            return@synthesize false
                        }
                        // AudioTrack may legally accept fewer samples than were
                        // offered even in blocking mode. Counting/dropping the
                        // unwritten tail caused clicks, missing words and wrong
                        // sentence offsets when a fast provider filled the
                        // lookahead buffer. Zero or a negative error cannot make
                        // progress, so abort this callback rather than spin.
                        if (written <= 0) {
                            writeFailure = IllegalStateException(
                                "AudioTrack write failed with code $written"
                            )
                            return@synthesize false
                        }
                        offset += written
                        framesWritten += written
                    }
                    job.isActive
                }
                // Returning false is the native cancellation contract and thus
                // yields Result.success. Convert an AudioTrack failure back into
                // a failure so retry/error handling does not silently skip the
                // sentence; a user seek/stop still has no writeFailure and exits
                // through the job cancellation checks below.
                writeFailure?.let { result = Result.failure(it) }
                if (!job.isActive) return
                // Retrying after AudioTrack accepted a partial chunk would
                // replay that prefix. Native synthesis failures normally happen
                // before PCM and remain safe to retry.
                if (result.isSuccess || writeFailure != null || attempt >= MAX_SYNTH_RETRIES) break
                attempt++
                android.util.Log.w("SkaldPlay", "render retry i=$i attempt=$attempt", result.exceptionOrNull())
                delay(SYNTH_RETRY_DELAY_MS)
                if (!job.isActive) return
            }
            if (result.isFailure) {
                // Never advance past a sentence that still fails after
                // retries. In particular, a system TTS callback can fail
                // before producing any PCM; the old code ignored Result and
                // rapidly skipped the whole book.
                val error = result.exceptionOrNull()
                android.util.Log.e("SkaldPlay", "render failed i=$i after $attempt retries", error)
                if (job.isActive) {
                    runCatching { track.pause() }
                    runCatching { track.flush() }
                    positionJob?.cancel()
                    positionJob = null
                    _state.update {
                        it.copy(
                            status = NarrationStatus.ERROR,
                            errorMessage = error?.message ?: "Narration failed"
                        )
                    }
                }
                return
            }
        }

        // The last write returns once the audio is buffered, not once it has
        // been heard — with the track's buffer that is seconds of speech still
        // queued. ENDED makes the service call stop(), which flushes the track,
        // so publishing it now clips the end of the book. Wait for the head.
        if (job.isActive) awaitDrain(track, framesWritten, job)
        if (job.isActive) _state.update { it.copy(status = NarrationStatus.ENDED) }
    }

    /**
     * Blocks until [track]'s playback head has consumed [totalFrames], so the
     * tail of the final sentence is actually heard. Gives up if the head stops
     * moving for [DRAIN_STALL_TIMEOUT_MS] while not paused (a stuck or released
     * track must not hang the end of a book); time spent paused does not count.
     */
    private suspend fun awaitDrain(track: AudioTrack, totalFrames: Long, job: Job) {
        var lastHead = -1L
        var lastProgressAt = System.currentTimeMillis()
        while (job.isActive) {
            // The head is an unsigned 32-bit count carried in a signed Int.
            val head = runCatching { track.playbackHeadPosition.toLong() and 0xFFFFFFFFL }
                .getOrNull() ?: return
            if (head >= totalFrames) return
            val now = System.currentTimeMillis()
            if (head != lastHead || _state.value.status == NarrationStatus.PAUSED) {
                lastHead = head
                lastProgressAt = now
            } else if (now - lastProgressAt > DRAIN_STALL_TIMEOUT_MS) {
                return
            }
            delay(DRAIN_POLL_MS)
        }
    }

    /**
     * Publish the audible position once a second.
     *
     * Driven by frames the track has actually played, not by which sentence is
     * being synthesized — synthesis runs ahead of the speaker, so using it would
     * make the progress bar lead the audio by a sentence.
     */
    private fun startPositionUpdates(track: AudioTrack) {
        positionJob?.cancel()
        positionJob = scope.launch {
            val sampleRate = engine.sampleRate.toLong()
            while (true) {
                kotlinx.coroutines.delay(POSITION_INTERVAL_MS)
                // ENDED and ERROR freeze the playback head for good; keep the
                // ticker alive only while the head can still move, instead of
                // spinning for ever re-reading a dead track.
                val status = _state.value.status
                if (status == NarrationStatus.ENDED || status == NarrationStatus.ERROR) break
                // Paused: publish nothing. The head should be frozen anyway,
                // but some OEM AudioTrack implementations keep ticking it
                // while writes are still draining into the buffer — which is
                // exactly when the user is staring at a paused progress bar.
                if (status == NarrationStatus.PAUSED) continue
                val frames = runCatching { track.playbackHeadPosition.toLong() }.getOrNull()
                    ?: continue
                // playbackHeadPosition is an unsigned 32-bit count in a signed
                // Int; ignore the wrap rather than report a negative position.
                if (frames < 0) continue
                val played = elapsedBeforeTrackMs + (frames * 1000L / sampleRate)
                // Nothing has been heard until the head has actually advanced a
                // frame — the first sentence's synthesis takes a moment — so keep
                // the overlay dark during that gap instead of racing the voice.
                val audible = if (frames > 0) audibleIndexAt(frames) else -1
                _state.update { current ->
                    // The visible sentence follows the playback head, not the
                    // synthesis loop: this is the line the "now playing" UI
                    // shows, and it must be what is actually being heard.
                    val audibleChanged = audible != current.audibleIndex
                    if (audible >= 0 && audibleChanged) {
                        val utterance = utterances.getOrNull(audible)
                        current.copy(
                            positionMs = played,
                            durationMs = maxOf(current.durationMs, played),
                            audibleIndex = audible,
                            index = audible,
                            speaker = utterance?.speaker,
                            text = utterance?.text.orEmpty()
                        )
                    } else {
                        current.copy(
                            positionMs = played,
                            durationMs = maxOf(current.durationMs, played),
                            audibleIndex = audible
                        )
                    }
                }
            }
        }
    }

    /**
     * The utterance whose audio the playback head currently sits in.
     *
     * Each sentence's audio begins at a known offset in the track, written just
     * before its samples stream in. The head advancing past that offset means the
     * sentence is what a listener is hearing right now — not merely what is being
     * synthesized. Returns -1 while no audio has started (the engine is still
     * rendering the very first sentence).
     */
    private fun audibleIndexAt(frames: Long): Int {
        var result = -1
        for (i in utterances.indices) {
            val offset = utteranceFrameOffsets[i]
            // Entries before the track's start index (a seek) and any sentence
            // not yet synthesized are -1; skip them, the rest are monotonic.
            if (offset < 0) continue
            if (offset <= frames) result = i else break
        }
        return result
    }

    private suspend fun teardownPlayback() {
        positionJob?.cancel()
        positionJob = null
        // Unblock the producer BEFORE joining it: with the track paused the
        // producer is parked inside a blocking write, which coroutine
        // cancellation cannot interrupt — cancelAndJoin would hang for ever
        // and every later seek/stop would silently do nothing. Flushing frees
        // the buffer so the pending write returns and the job can finish.
        audioTrack?.let { track ->
            runCatching {
                track.pause()
                track.flush()
                track.stop()
            }
        }
        playbackJob?.cancelAndJoin()
        playbackJob = null
        audioTrack?.let { track ->
            runCatching { track.release() }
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

        /** How often the audible position is republished. */
        const val POSITION_INTERVAL_MS = 100L

        /** How often to re-read the playback head while the last sentence drains. */
        const val DRAIN_POLL_MS = 50L

        /** A head that has not moved for this long (unpaused) is treated as drained. */
        const val DRAIN_STALL_TIMEOUT_MS = 3_000L

        /** Transient synth failures get this many extra attempts before ERROR. */
        const val MAX_SYNTH_RETRIES = 2
        const val SYNTH_RETRY_DELAY_MS = 400L

        /**
         * Average speech rate at 1.0x, used to estimate the parts of the book
         * that have not been synthesized. ~150 words per minute of English prose.
         */
        const val CHARS_PER_SECOND = 14f
    }
}
