/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import java.io.File
import com.skald.data.audio.PlaybackFocusFactory
import com.skald.domain.audiobook.AudiobookPlaybackState
import com.skald.domain.audiobook.AudiobookPlaybackStatus
import com.skald.domain.model.library.Book
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plays a generated audiobook chapter by chapter through Android's [MediaPlayer].
 *
 * Exactly one [MediaPlayer] is alive for the current chapter file; completion
 * advances to the next chapter, which is how "skip chapter" and "seek" stay
 * tractable with chapter-at-a-time files. The listening position is persisted
 * as playback progresses and again on pause, stop and chapter change, so the
 * next listen resumes where the last one stopped.
 */
@Singleton
class AudiobookPlayer @Inject constructor(
    private val storage: AudiobookStorage,
    private val preferences: AudiobookPreferences,
    focusFactory: PlaybackFocusFactory
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _state = MutableStateFlow(AudiobookPlaybackState())
    val state: StateFlow<AudiobookPlaybackState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var book: Book = Book.default
    private var chapterTitles: List<String> = emptyList()
    private var positionSaver: Job? = null

    /**
     * Bumped by every [playChapter] call (and by [stop]/[release]) so a
     * [awaitChapterThenPlay] poll from a superseded call — the user skipped,
     * sought or stopped while it was waiting on a still-rendering file — can
     * tell it is stale and must not resurrect playback.
     */
    private var playToken = 0

    // Acts on the media directly so a system pause is not taken for the user's.
    private val focus = focusFactory.create(pausePlayback = ::pauseMedia, resumePlayback = ::resumeMedia)

    /** Load a book's audiobook at [chapterIndex], resuming from [startMs] at [speed]. */
    fun load(
        book: Book,
        chapterTitles: List<String>,
        chapterIndex: Int,
        startMs: Long,
        speed: Float
    ) {
        this.book = book
        this.chapterTitles = chapterTitles
        stopPositionSaver()
        mediaPlayer?.release()
        mediaPlayer = null
        _state.value = AudiobookPlaybackState(
            bookId = book.id,
            chapterIndex = chapterIndex.coerceIn(0, (chapterTitles.size - 1).coerceAtLeast(0)),
            chapterCount = chapterTitles.size,
            status = AudiobookPlaybackStatus.LOADING,
            positionMs = startMs,
            speed = speed,
            bookTitle = book.title,
            chapterTitle = chapterTitles.getOrNull(chapterIndex).orEmpty(),
            coverUri = book.coverImage
        )
        playChapter(_state.value.chapterIndex, startMs)
    }

    fun play() {
        if (mediaPlayer == null || _state.value.status == AudiobookPlaybackStatus.PLAYING) return
        if (focus.onPlay()) resumeMedia() else refuseFocus()
    }

    fun pause() {
        focus.onPause()
        pauseMedia()
    }

    private fun resumeMedia() {
        val player = mediaPlayer ?: return
        if (_state.value.status == AudiobookPlaybackStatus.PLAYING) return
        player.start()
        startPositionSaver()
        _state.update { it.copy(status = AudiobookPlaybackStatus.PLAYING, errorMessage = null) }
    }

    /** Focus refused (a call is up): keep the prepared chapter so play works later. */
    private fun refuseFocus() {
        _state.update { it.copy(status = AudiobookPlaybackStatus.ERROR, errorMessage = FOCUS_REFUSED) }
    }

    private fun pauseMedia() {
        val player = mediaPlayer ?: return
        if (_state.value.status != AudiobookPlaybackStatus.PLAYING) return
        player.pause()
        stopPositionSaver()
        persistPosition()
        _state.update { it.copy(status = AudiobookPlaybackStatus.PAUSED) }
    }

    fun togglePlayPause() {
        if (_state.value.status == AudiobookPlaybackStatus.PLAYING) pause() else play()
    }

    fun seekToMs(positionMs: Long) {
        val player = mediaPlayer ?: return
        val target = positionMs.coerceIn(0L, player.duration.toLong().coerceAtLeast(0))
        player.seekTo(target.toInt())
        _state.update { it.copy(positionMs = target) }
    }

    fun setSpeed(speed: Float) {
        val player = mediaPlayer ?: return
        val clamped = speed.coerceIn(0.5f, 3f)
        runCatching {
            player.playbackParams = PlaybackParams().setSpeed(clamped)
        }
        _state.update { it.copy(speed = clamped) }
        persistSpeed()
    }

    /** Next chapter; at the end of the book, do nothing. */
    fun nextChapter() {
        val next = _state.value.chapterIndex + 1
        if (next >= _state.value.chapterCount) return
        persistPosition()
        playChapter(next, 0L)
    }

    /** Restart the current chapter near its start, else go to the previous one. */
    fun previousChapter() {
        val current = _state.value
        val restartWindow = 5000L
        if (current.positionMs > restartWindow) {
            playChapter(current.chapterIndex, 0L)
        } else {
            val previous = current.chapterIndex - 1
            if (previous < 0) return
            persistPosition()
            playChapter(previous, 0L)
        }
    }

    fun stop() {
        playToken++
        focus.onStop()
        stopPositionSaver()
        persistPosition()
        mediaPlayer?.release()
        mediaPlayer = null
        _state.value = AudiobookPlaybackState()
    }

    fun release() {
        playToken++
        focus.onStop()
        stopPositionSaver()
        mediaPlayer?.release()
        mediaPlayer = null
        _state.value = AudiobookPlaybackState()
    }

    private fun playChapter(chapterIndex: Int, startMs: Long) {
        val token = ++playToken
        val index = chapterIndex.coerceIn(0, (chapterTitles.size - 1).coerceAtLeast(0))
        val file = storage.chapterFile(book.id, index)
        if (!file.exists()) {
            // Generation renders chapters in order and runs several times
            // faster than real time, so the file is almost always there
            // before the listener catches up to it — this is just that race,
            // not a missing chapter. Show LOADING and poll briefly instead of
            // skipping past audio that is seconds away from existing.
            stopPositionSaver()
            mediaPlayer?.release()
            mediaPlayer = null
            _state.update {
                it.copy(
                    chapterIndex = index,
                    positionMs = 0L,
                    status = AudiobookPlaybackStatus.LOADING,
                    errorMessage = null
                )
            }
            scope.launch { awaitChapterThenPlay(index, token) }
            return
        }
        startChapterMedia(index, startMs, file)
    }

    /** Polls for a chapter file that generation has not finished writing yet. */
    private suspend fun awaitChapterThenPlay(index: Int, token: Int) {
        val file = storage.chapterFile(book.id, index)
        val deadline = System.currentTimeMillis() + CHAPTER_WAIT_TIMEOUT_MS
        while (!file.exists() && System.currentTimeMillis() < deadline) {
            delay(CHAPTER_WAIT_POLL_MS)
            if (token != playToken) return // superseded by a newer skip/seek/stop
        }
        if (token != playToken) return
        if (!file.exists()) {
            // Generation failed or was cancelled: say so instead of skipping audio.
            fail("Chapter ${index + 1} was not generated. Generate the audiobook again.")
            return
        }
        startChapterMedia(index, 0L, file)
    }

    private fun startChapterMedia(index: Int, startMs: Long, file: File) {
        stopPositionSaver()
        mediaPlayer?.release()
        val player = MediaPlayer()
        mediaPlayer = player
        _state.update {
            it.copy(
                chapterIndex = index,
                chapterTitle = chapterTitles.getOrNull(index).orEmpty(),
                positionMs = startMs,
                status = AudiobookPlaybackStatus.LOADING,
                errorMessage = null
            )
        }

        try {
            player.setDataSource(file.absolutePath)
            player.prepare()
        } catch (e: Exception) { // IOException, IllegalArgument/State, Security: all mean "unplayable file"
            fail("Chapter ${index + 1} cannot be played: the file is missing or damaged (${e.message}).")
            return
        }
        player.setOnErrorListener { _, what, extra ->
            fail("Chapter ${index + 1} stopped playing (media error $what/$extra).")
            true
        }
        player.setOnCompletionListener { advanceOrFinish() }
        player.setPlaybackParams(PlaybackParams().setSpeed(_state.value.speed))
        if (startMs > 0) player.seekTo(startMs.toInt())
        if (!focus.onPlay()) {
            _state.update { it.copy(durationMs = player.duration.toLong().coerceAtLeast(0)) }
            refuseFocus()
            return
        }
        player.start()
        _state.update {
            it.copy(
                status = AudiobookPlaybackStatus.PLAYING,
                durationMs = player.duration.toLong().coerceAtLeast(0),
                positionMs = startMs
            )
        }
        startPositionSaver()
        persistPosition()
    }

    /** Drop the media and park in ERROR with [message]; the position saved last stays. */
    private fun fail(message: String) {
        playToken++
        stopPositionSaver()
        mediaPlayer?.release()
        mediaPlayer = null
        focus.onStop()
        _state.update { it.copy(status = AudiobookPlaybackStatus.ERROR, errorMessage = message) }
    }

    /** Completed a chapter: play the next one, or park at the end of the book. */
    private fun advanceOrFinish() {
        stopPositionSaver()
        persistPosition()
        val next = _state.value.chapterIndex + 1
        if (next < chapterTitles.size) {
            playChapter(next, 0L)
        } else {
            mediaPlayer?.release()
            mediaPlayer = null
            focus.onStop()
            _state.update { it.copy(status = AudiobookPlaybackStatus.PAUSED) }
        }
    }

    private fun startPositionSaver() {
        stopPositionSaver()
        positionSaver = scope.launch {
            while (true) {
                delay(POSITION_SAVE_INTERVAL_MS)
                persistPosition()
            }
        }
    }

    private fun stopPositionSaver() {
        positionSaver?.cancel()
        positionSaver = null
    }

    private fun persistPosition() {
        val current = _state.value
        if (current.bookId < 0) return
        val ms = mediaPlayer?.currentPosition?.toLong() ?: current.positionMs
        scope.launch {
            preferences.savePosition(current.bookId, current.chapterIndex, ms)
        }
    }

    private fun persistSpeed() {
        val current = _state.value
        if (current.bookId < 0) return
        scope.launch { preferences.saveSpeed(current.bookId, current.speed) }
    }

    private companion object {
        const val FOCUS_REFUSED = "Another app is using audio (a call?). Press play again when it ends."
        const val POSITION_SAVE_INTERVAL_MS = 5_000L

        /** How long to wait for a chapter still being rendered before giving up. */
        const val CHAPTER_WAIT_TIMEOUT_MS = 120_000L
        const val CHAPTER_WAIT_POLL_MS = 1_000L
    }
}