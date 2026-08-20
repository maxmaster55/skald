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
    private val preferences: AudiobookPreferences
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _state = MutableStateFlow(AudiobookPlaybackState())
    val state: StateFlow<AudiobookPlaybackState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var book: Book = Book.default
    private var chapterTitles: List<String> = emptyList()
    private var positionSaver: Job? = null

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
        val player = mediaPlayer ?: return
        if (_state.value.status == AudiobookPlaybackStatus.PLAYING) return
        player.start()
        startPositionSaver()
        _state.update { it.copy(status = AudiobookPlaybackStatus.PLAYING) }
    }

    fun pause() {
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
        stopPositionSaver()
        persistPosition()
        mediaPlayer?.release()
        mediaPlayer = null
        _state.value = AudiobookPlaybackState()
    }

    fun release() {
        stopPositionSaver()
        mediaPlayer?.release()
        mediaPlayer = null
        _state.value = AudiobookPlaybackState()
    }

    private fun playChapter(chapterIndex: Int, startMs: Long) {
        val index = chapterIndex.coerceIn(0, (chapterTitles.size - 1).coerceAtLeast(0))
        val file = storage.chapterFile(book.id, index)
        if (!file.exists()) {
            // File gone (deleted or being regenerated): skip to the next chapter
            // rather than playing silence, or stop if there is nothing left.
            if (index + 1 < chapterTitles.size) playChapter(index + 1, 0L) else stop()
            return
        }

        stopPositionSaver()
        mediaPlayer?.release()
        val player = MediaPlayer()
        mediaPlayer = player
        _state.update {
            it.copy(
                chapterIndex = index,
                chapterTitle = chapterTitles.getOrNull(index).orEmpty(),
                positionMs = startMs,
                status = AudiobookPlaybackStatus.LOADING
            )
        }

        player.setDataSource(file.absolutePath)
        player.prepare()
        player.setOnCompletionListener { advanceOrFinish() }
        player.setPlaybackParams(PlaybackParams().setSpeed(_state.value.speed))
        if (startMs > 0) player.seekTo(startMs.toInt())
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
        const val POSITION_SAVE_INTERVAL_MS = 5_000L
    }
}