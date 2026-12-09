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
import com.skald.data.tts.TtsEngineProvider
import com.skald.data.tts.playback.NarrationController
import com.skald.domain.audiobook.AudiobookEstimate
import com.skald.domain.audiobook.AudiobookMath
import com.skald.domain.audiobook.AudiobookPlaybackState
import com.skald.domain.audiobook.AudiobookProgress
import com.skald.domain.audiobook.AudiobookRepository
import com.skald.domain.audiobook.AudiobookStatus
import com.skald.domain.audiobook.AudiobookVoiceOption
import com.skald.domain.audiobook.ChapterPlanner
import com.skald.domain.repository.AnalysisRepository
import com.skald.domain.repository.BookRepository
import com.skald.domain.tts.TtsEngineId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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
    private val analysisRepository: AnalysisRepository,
    private val generator: AudiobookGenerator,
    private val storage: AudiobookStorage,
    private val preferences: AudiobookPreferences,
    private val player: AudiobookPlayer,
    private val narration: NarrationController,
    private val engines: TtsEngineProvider
) : AudiobookRepository {

    private val planner = ChapterPlanner()
    private val plans = com.skald.domain.audiobook.PlanCache<List<com.skald.domain.audiobook.ChapterPlan>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /**
     * See [ChapterPlanner.plan]'s [com.skald.domain.model.analysis.BookChapter] param.
     * Segments the whole book, so it runs on Default: [scope] is Main and Play
     * used to freeze for the length of a novel's segmentation.
     */
    private suspend fun planFor(bookId: Int): List<com.skald.domain.audiobook.ChapterPlan> =
        withContext(Dispatchers.Default) {
            val text = bookRepository.getText(bookId).getOrElse { emptyList() }
            val analysisChapters = analysisRepository.observeChapters(bookId).first()
            // Hashing is linear and cheap next to segmenting; it keys the cache
            // on content so an edited book never reuses an old plan.
            val fingerprint = 31 * text.hashCode() + analysisChapters.hashCode()
            plans.getOrPut(bookId, fingerprint) { planner.plan(text, analysisChapters) }
        }

    /**
     * The stored row is the authority on *state*; the generator's live flow only
     * refines the counters inside that state while it is actually running. A
     * stale snapshot cannot outrank the database, because the database is
     * written by the same transaction that does the work.
     */
    override fun observeProgress(bookId: Int): Flow<AudiobookProgress?> =
        database.audiobookDao.observeForBook(bookId)
            .flatMapLatest { stored ->
                // Stat the files once per row change, not once per live sentence.
                val completeBytes by lazy { storage.sizeBytes(bookId) }
                val chapters = stored
                    ?.let { database.audiobookDao.observeChapters(it.id) }
                    ?: flowOf(emptyList())
                combine(chapters, generator.progress) { rows, live ->
                    stored?.let { toProgress(it, rows, live, bookId) { completeBytes } }
                }
            }
            .distinctUntilChanged()

    override suspend fun getProgress(bookId: Int): AudiobookProgress? = withContext(Dispatchers.IO) {
        val stored = database.audiobookDao.getForBook(bookId)
        val chapters = stored?.let { database.audiobookDao.getChapters(it.id) }.orEmpty()
        stored?.let { toProgress(it, chapters, generator.progress.value, bookId) { storage.sizeBytes(bookId) } }
    }

    override fun requestGeneration(
        bookId: Int,
        engineId: TtsEngineId?,
        startChapterIndex: Int,
        bufferChapters: Int,
        force: Boolean
    ) {
        AudiobookGenerationService.generate(
            application, bookId, engineId, startChapterIndex, bufferChapters
        )
    }

    override suspend fun chapterTitles(bookId: Int): List<String> = withContext(Dispatchers.IO) {
        planFor(bookId).map { it.title }
    }

    override suspend fun setBufferChapters(bookId: Int, count: Int) = withContext(Dispatchers.IO) {
        database.audiobookDao.setBufferChapters(bookId, count.coerceAtLeast(0))
    }

    override val defaultBufferChapters: Flow<Int> get() = preferences.defaultBufferChapters

    override suspend fun setDefaultBufferChapters(count: Int) =
        preferences.setDefaultBufferChapters(count)

    override fun resumeUnfinished() {
        // Process-start resume is a DB preflight, not an unconditional FGS launch.
        scope.launch {
            val abandoned = withContext(Dispatchers.IO) {
                database.audiobookDao.getAbandoned().isNotEmpty()
            }
            if (abandoned) {
                AudiobookGenerationService.resumeAll(application)
            }
        }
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
        val plans = planFor(bookId)
        val durationMs = plans.sumOf { AudiobookMath.estimateDurationMs(it.charCount) }
        AudiobookEstimate(
            bookId = bookId,
            chapterCount = plans.size,
            durationMs = durationMs,
            bytes = AudiobookMath.estimateBytes(durationMs, ESTIMATE_SAMPLE_RATE)
        )
    }

    /**
     * Ranks every installed voice/engine by how long it is expected to take to
     * convert this specific book, fastest first.
     *
     * The per-engine speed comes from [com.skald.domain.tts.TtsModel.realTimeFactor]
     * — seconds of compute per second of resulting audio, measured on reference
     * hardware — rather than a fresh on-device benchmark: every engine already
     * publishes this number for the exact same "how fast is this going to be"
     * question the voice-quality settings screen asks, so reusing it keeps one
     * source of truth and makes the picker open instantly instead of running a
     * multi-engine synthesis race first. It is a baseline, not a live
     * measurement of this phone, so actual conversion time can differ with
     * thermal throttling or background load.
     */
    override suspend fun voiceOptions(bookId: Int): List<AudiobookVoiceOption> = withContext(Dispatchers.IO) {
        val plans = planFor(bookId)
        val totalChars = plans.sumOf { it.charCount }
        val audioSeconds = totalChars / AudiobookMath.CHARS_PER_SECOND

        val options = TtsEngineId.entries
            .filter { engines.isInstalled(it) }
            .map { id ->
                val model = engines.engine(id).model
                val conversionMs = (audioSeconds * model.realTimeFactor * 1000).toLong().coerceAtLeast(0)
                Triple(id, model, conversionMs)
            }
            .sortedBy { it.third }

        val fastestMs = options.minOfOrNull { it.third }
        options.map { (id, model, conversionMs) ->
            AudiobookVoiceOption(
                engineId = id,
                displayName = model.displayName,
                summary = model.summary,
                conversionMs = conversionMs,
                isFastest = conversionMs == fastestMs
            )
        }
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
            val titles = withContext(Dispatchers.IO) {
                database.audiobookDao.getForBook(bookId)
                    ?.let { storedChapterTitles(database.audiobookDao.getChapters(it.id)) }
            } ?: planFor(bookId).map { it.title }
            val position = preferences.position(bookId)
            val speed = preferences.speed(bookId)
            // No saved position yet (first listen): start where generation was
            // asked to, not chapter 0 — chapters before that were never
            // rendered and never will be.
            val startChapter = position?.chapterIndex
                ?: database.audiobookDao.getForBook(bookId)?.startChapterIndex
                ?: 0
            player.load(
                book = book,
                chapterTitles = titles,
                chapterIndex = startChapter,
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
        bookId: Int,
        completeBytes: () -> Long
    ): AudiobookProgress {
        val status = runCatching { AudiobookStatus.valueOf(stored.status) }
            .getOrDefault(AudiobookStatus.FAILED)
        val chapterCount = chapters.size
        // A SKIPPED chapter (before the chosen start) is settled, not pending —
        // it counts the same as COMPLETE here, matching how the generator's
        // own live stream counts it while a render is actually running.
        val completedChapters = chapters.count {
            it.status == CHAPTER_COMPLETE || it.status == CHAPTER_SKIPPED
        }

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
                completeBytes()
            } else {
                live?.writtenBytes ?: 0L
            },
            estimatedBytes = live?.estimatedBytes
                ?: AudiobookMath.estimateBytes(stored.durationMs, ESTIMATE_SAMPLE_RATE),
            error = stored.error,
            updatedAt = stored.updatedAt,
            startChapterIndex = stored.startChapterIndex,
            bufferChapters = stored.bufferChapters
        )
    }

    private companion object {
        const val ESTIMATE_SAMPLE_RATE = 24000
        const val COMPLETE_STATUS = "COMPLETE"
        const val CHAPTER_COMPLETE = "COMPLETE"
        const val CHAPTER_SKIPPED = "SKIPPED"
    }
}

/**
 * The titles generation stored on its chapter rows, in chapter order — what
 * Play lists without re-segmenting the book. Null when there are no rows yet
 * or any row predates stored titles (v26); the caller plans the book then.
 */
internal fun storedChapterTitles(rows: List<AudiobookChapterEntity>): List<String>? {
    if (rows.isEmpty()) return null
    return rows.sortedBy { it.chapterIndex }.map { it.title ?: return null }
}
