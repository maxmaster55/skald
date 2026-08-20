/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import android.app.Application
import com.skald.data.local.dto.AudiobookChapterEntity
import com.skald.data.local.dto.AudiobookEntity
import com.skald.data.local.room.BookDatabase
import com.skald.data.tts.playback.NarrationController
import com.skald.domain.audiobook.AudiobookEstimate
import com.skald.domain.audiobook.AudiobookMath
import com.skald.domain.audiobook.AudiobookPlaybackState
import com.skald.domain.audiobook.AudiobookProgress
import com.skald.domain.audiobook.AudiobookRepository
import com.skald.domain.audiobook.AudiobookStatus
import com.skald.domain.audiobook.ChapterPlanner
import com.skald.domain.repository.BookRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AudiobookRepositoryImpl @Inject constructor(
    private val application: Application,
    private val database: BookDatabase,
    private val bookRepository: BookRepository,
    private val generator: AudiobookGenerator,
    private val storage: AudiobookStorage,
    private val preferences: AudiobookPreferences,
    private val player: AudiobookPlayer,
    private val narration: NarrationController
) : AudiobookRepository {

    private val planner = ChapterPlanner()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /**
     * The stored row is the authority on *state*; the generator's live flow only
     * refines the counters inside that state while it is actually running. A
     * stale snapshot cannot outrank the database, because the database is
     * written by the same transaction that does the work.
     */
    override fun observeProgress(bookId: Int): Flow<AudiobookProgress?> =
        database.audiobookDao.observeForBook(bookId)
            .flatMapLatest { stored ->
                val chapters = stored
                    ?.let { database.audiobookDao.observeChapters(it.id) }
                    ?: flowOf(emptyList())
                combine(chapters, generator.progress) { rows, live ->
                    stored?.let { toProgress(it, rows, live, bookId) }
                }
            }
            .distinctUntilChanged()

    override suspend fun getProgress(bookId: Int): AudiobookProgress? = withContext(Dispatchers.IO) {
        val stored = database.audiobookDao.getForBook(bookId)
        val chapters = stored?.let { database.audiobookDao.getChapters(it.id) }.orEmpty()
        stored?.let { toProgress(it, chapters, generator.progress.value, bookId) }
    }

    override fun requestGeneration(bookId: Int, force: Boolean) {
        AudiobookGenerationService.generate(application, bookId)
    }

    override fun resumeUnfinished() {
        AudiobookGenerationService.resumeAll(application)
    }

    override fun cancelGeneration(bookId: Int) {
        AudiobookGenerationService.cancel(application, bookId)
    }

    override suspend fun delete(bookId: Int): Unit = withContext(Dispatchers.IO) {
        if (player.state.value.bookId == bookId) player.release()
        AudiobookPlaybackService.stop(application)
        storage.deleteBook(bookId)
        preferences.clear(bookId)
        database.audiobookDao.getForBook(bookId)?.let { row ->
            database.audiobookDao.deleteChapters(row.id)
            database.audiobookDao.deleteForBook(bookId)
        }
        Unit
    }

    override suspend fun estimate(bookId: Int): AudiobookEstimate = withContext(Dispatchers.IO) {
        val text = bookRepository.getText(bookId).getOrElse { emptyList() }
        val plans = planner.plan(text)
        val durationMs = plans.sumOf { AudiobookMath.estimateDurationMs(it.charCount) }
        AudiobookEstimate(
            bookId = bookId,
            chapterCount = plans.size,
            durationMs = durationMs,
            bytes = AudiobookMath.estimateBytes(durationMs, ESTIMATE_SAMPLE_RATE)
        )
    }

    override suspend fun isAvailable(bookId: Int): Boolean = withContext(Dispatchers.IO) {
        val row = database.audiobookDao.getForBook(bookId) ?: return@withContext false
        row.status == COMPLETE_STATUS && storage.sizeBytes(bookId) > 0
    }

    /* ---- playback ---- */

    override val playback: StateFlow<AudiobookPlaybackState> get() = player.state

    override fun play(bookId: Int) {
        // Live narration and generated playback must not both be active; stop
        // narration before handing the lock screen over to this book.
        narration.stop()
        AudiobookPlaybackService.start(application)
        scope.launch {
            val book = bookRepository.getBook(bookId).getOrNull() ?: return@launch
            val titles = planner.plan(
                bookRepository.getText(bookId).getOrElse { emptyList() }
            ).map { it.title }
            val position = preferences.position(bookId)
            val speed = preferences.speed(bookId)
            player.load(
                book = book,
                chapterTitles = titles,
                chapterIndex = position?.chapterIndex ?: 0,
                startMs = position?.positionMs ?: 0L,
                speed = speed
            )
        }
    }

    override fun togglePlayPause() = player.togglePlayPause()

    override fun nextChapter() = player.nextChapter()

    override fun previousChapter() = player.previousChapter()

    override fun seekToMs(positionMs: Long) = player.seekToMs(positionMs)

    override fun setSpeed(speed: Float) = player.setSpeed(speed)

    override fun stopPlayback() {
        player.release()
        AudiobookPlaybackService.stop(application)
    }

    /* ---- mapping ---- */

    private fun toProgress(
        stored: AudiobookEntity,
        chapters: List<AudiobookChapterEntity>,
        live: AudiobookProgress?,
        bookId: Int
    ): AudiobookProgress {
        val status = runCatching { AudiobookStatus.valueOf(stored.status) }
            .getOrDefault(AudiobookStatus.FAILED)
        val chapterCount = chapters.size
        val completedChapters = chapters.count { it.status == CHAPTER_COMPLETE }

        // The live snapshot refines only a row the generator genuinely owns.
        val refining = live != null &&
            live.bookId == bookId &&
            live.status == AudiobookStatus.GENERATING &&
            status == AudiobookStatus.GENERATING

        return AudiobookProgress(
            bookId = bookId,
            status = status,
            completedChapters = if (refining) live.completedChapters else completedChapters,
            chapterCount = if (refining) live.chapterCount else chapterCount,
            currentChapter = if (refining) live.currentChapter else -1,
            fraction = if (refining) live.fraction else stored.progress.coerceIn(0f, 1f),
            durationMs = stored.durationMs,
            estimatedDurationMs = live?.estimatedDurationMs ?: stored.durationMs,
            writtenBytes = if (status == AudiobookStatus.COMPLETE) {
                storage.sizeBytes(bookId)
            } else {
                live?.writtenBytes ?: 0L
            },
            estimatedBytes = live?.estimatedBytes
                ?: AudiobookMath.estimateBytes(stored.durationMs, ESTIMATE_SAMPLE_RATE),
            error = stored.error,
            updatedAt = stored.updatedAt
        )
    }

    private companion object {
        const val ESTIMATE_SAMPLE_RATE = 24000
        const val COMPLETE_STATUS = "COMPLETE"
        const val CHAPTER_COMPLETE = "COMPLETE"
    }
}