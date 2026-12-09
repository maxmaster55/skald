/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis

import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.data.analysis.genre.GenreDetector
import com.skald.data.analysis.stages.ChapterDetectionStage
import com.skald.data.analysis.stages.CharacterExtractionStage
import com.skald.data.analysis.stages.EmbeddingStage
import com.skald.data.analysis.stages.MetadataStage
import com.skald.data.analysis.stages.RelationshipExtractionStage
import com.skald.data.analysis.stages.TextExtractionStage
import com.skald.data.converter.StringListConverter
import com.skald.data.local.dto.AnalysisStageEntity
import com.skald.data.local.dto.BookAnalysisEntity
import com.skald.data.local.room.BookDatabase
import com.skald.data.tts.CharacterAnalyzerProvider
import com.skald.data.tts.TtsPreferences
import com.skald.domain.analysis.AnalysisStageRunner
import com.skald.domain.analysis.StageProgress
import com.skald.domain.model.analysis.AnalysisProgress
import com.skald.domain.model.analysis.AnalysisStage
import com.skald.domain.model.analysis.AnalysisStatus
import com.skald.domain.repository.BookRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "NovelAnalyzer"

/**
 * Runs a book through the pipeline, one stage at a time, and remembers where it
 * got to.
 *
 * Resumability is the whole design. Every stage's outcome is written to
 * `AnalysisStageEntity` as it finishes, so a run that is killed — by the user
 * leaving, by the system reclaiming memory, by a crash — restarts at the first
 * stage that is not already DONE rather than from the beginning. That matters
 * because the last stage of a long novel is tens of thousands of embeddings, and
 * redoing it because character extraction was interrupted would be unforgivable
 * on a phone.
 *
 * Failures stop the pipeline but do not erase it: the stage is marked FAILED
 * with its message and the attempt count goes up, which is what the retry button
 * in the UI acts on. Cancellation is different — the stage goes back to PENDING,
 * because a user who cancelled has not told us the work was wrong, only that
 * they wanted it to stop.
 */
@Singleton
class NovelAnalyzer @Inject constructor(
    private val database: BookDatabase,
    private val bookRepository: BookRepository,
    private val embeddings: EmbeddingEngineProvider,
    private val analyzers: CharacterAnalyzerProvider,
    private val ttsPreferences: TtsPreferences,
    private val metadataSearch: com.skald.data.metadata.BookMetadataSearch,
    private val coverImageHandler: com.skald.domain.service.CoverImageHandler,
    private val audiobookStorage: com.skald.data.audiobook.AudiobookStorage,
    private val genreDetector: GenreDetector
) {

    private val _progress = MutableStateFlow<AnalysisProgress?>(null)

    /** Formats genres for storage exactly as the entity's converter does. */
    private val stringListConverter = StringListConverter()

    /** The live view for the notification and any screen that happens to be open. */
    val progress = _progress.asStateFlow()

    /**
     * Stages with no runner are not errors — they are the parts of the pipeline
     * that have not been built yet. They are marked SKIPPED and the run
     * continues, so adding entity extraction later is a matter of putting a
     * runner in this list.
     */
    private val runners: List<AnalysisStageRunner<AnalysisContext>>
        get() = listOf(
            MetadataStage(
                metadataSearch, bookRepository, coverImageHandler, ttsPreferences
            ),
            TextExtractionStage(),
            ChapterDetectionStage(),
            CharacterExtractionStage(analyzers, ttsPreferences),
            RelationshipExtractionStage(),
            EmbeddingStage(embeddings)
            // No runner for AnalysisStage.IMAGE_DISCOVERY any more — the
            // automatic background character-image search was removed. Old
            // rows in analysis_stage still carry that enum value from past
            // runs, so the constant stays; a stage with no runner is simply
            // skipped rather than an error, which is what makes this safe.
        )

    /**
     * Analyse one book, resuming from wherever the last run stopped.
     *
     * @param force re-run every stage, even ones already marked DONE. Used by
     *        the "re-analyse" action and after an embedding model change.
     */
    suspend fun analyze(bookId: Int, force: Boolean = false) {
        val book = bookRepository.getBook(bookId).getOrElse {
            logE(TAG, "Cannot analyse [$bookId]: ${it.message}")
            return
        }

        val dao = database.analysisDao
        if (force) dao.deleteStages(bookId)

        val existing = dao.getAnalysis(bookId)
        val attempt = existing?.attempt ?: 0
        // Only DONE counts as finished. SKIPPED means "couldn't then" — the
        // setting was off, the device was offline, the runner did not exist yet
        // — so it must run again on a later pass or a feature that has since
        // been built would never start for books analysed before it existed.
        val completed = dao.getStages(bookId)
            .filter { it.status == AnalysisStatus.DONE.name }
            .map { it.stage }
            .toSet()

        val context = AnalysisContext(book, database, bookRepository)
        var current = AnalysisProgress(
            bookId = bookId,
            bookTitle = book.title,
            attempt = attempt
        )

        suspend fun publish(progress: AnalysisProgress) {
            current = progress
            _progress.value = progress
            dao.upsertAnalysis(
                BookAnalysisEntity(
                    bookId = bookId,
                    stage = progress.stage.name,
                    status = progress.status.name,
                    currentItem = progress.currentItem,
                    completedItems = progress.completedItems,
                    totalItems = progress.totalItems,
                    error = progress.error,
                    attempt = progress.attempt,
                    // A resumed run that never re-reads the text keeps the stored totals.
                    totalCharacters = context.totalCharacters.takeIf { it > 0 } ?: existing?.totalCharacters ?: 0,
                    totalWords = context.totalWords.takeIf { it > 0 } ?: existing?.totalWords ?: 0,
                    createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }

        try {
            for (stage in AnalysisStage.pipeline) {
                if (stage.name in completed && !force) continue

                val runner = runners.firstOrNull { it.stage == stage }
                val available = runner?.isAvailable(context) ?: false

                publish(
                    current.copy(
                        stage = stage,
                        status = AnalysisStatus.RUNNING,
                        completedItems = 0,
                        totalItems = 0,
                        currentItem = null,
                        error = null
                    )
                )

                if (runner == null || !available) {
                    markStage(bookId, stage, AnalysisStatus.SKIPPED, 0, 0, null)
                    continue
                }

                // Writing every single item to disk would make progress reporting
                // cost more than the work it reports on, so persistence is
                // throttled while the in-memory flow stays live for the UI.
                var lastWrite = 0L
                runner.run(context) { stageProgress: StageProgress ->
                    val now = System.currentTimeMillis()
                    val updated = current.copy(
                        stage = stage,
                        status = AnalysisStatus.RUNNING,
                        completedItems = stageProgress.completedItems,
                        totalItems = stageProgress.totalItems,
                        currentItem = stageProgress.currentItem
                    )
                    current = updated
                    _progress.value = updated

                    if (now - lastWrite > PERSIST_INTERVAL_MS) {
                        lastWrite = now
                        publish(updated)
                    }
                }

                markStage(
                    bookId,
                    stage,
                    AnalysisStatus.DONE,
                    current.completedItems,
                    current.totalItems,
                    null
                )
                logI(TAG, "Stage $stage complete for [$bookId].")

                // Genres ride along right after the text exists, while the
                // parse is still warm in the context. A side product, not a
                // stage: it must never fail the run that produced it.
                if (stage == AnalysisStage.TEXT_EXTRACTION) {
                    detectAndPersistGenres(bookId, context)
                }
            }

            publish(
                current.copy(
                    stage = AnalysisStage.COMPLETE,
                    status = AnalysisStatus.DONE,
                    currentItem = null,
                    error = null
                )
            )
        } catch (cancellation: CancellationException) {
            // Back to PENDING, not FAILED: the next run should pick this stage up
            // again rather than treat it as broken.
            //
            // withContext(NonCancellable) is load-bearing. Room's suspend queries
            // check the job before they run, so writing this from an already
            // cancelled coroutine throws instead of writing — leaving the stage
            // marked RUNNING for ever and the UI still showing a live analysis
            // the user had just stopped.
            withContext(NonCancellable) {
                markStage(bookId, current.stage, AnalysisStatus.PENDING, 0, 0, null)
                // The book-level row too, not just the stage. The UI reads the
                // stored row as the source of truth, so a run cancelled without
                // this write stays RUNNING on screen forever — the Stop button
                // never reverts and the Start one never comes back.
                publish(current.copy(status = AnalysisStatus.CANCELLED))
            }
            throw cancellation
        } catch (error: Exception) {
            logE(TAG, "Analysis of [$bookId] failed at ${current.stage}: ${error.message}")
            markStage(
                bookId,
                current.stage,
                AnalysisStatus.FAILED,
                current.completedItems,
                current.totalItems,
                error.message
            )
            publish(
                current.copy(
                    status = AnalysisStatus.FAILED,
                    error = error.message ?: "Analysis failed",
                    attempt = attempt + 1
                )
            )
        } finally {
            context.release()
        }
    }

    /** Throw away everything derived from a book, e.g. when it is deleted. */
    suspend fun clear(bookId: Int) {
        database.analysisDao.deleteStages(bookId)
        database.analysisDao.deleteAnalysis(bookId)
        database.analysisDao.deleteChapters(bookId)
        database.chunkDao.deleteEmbeddings(bookId)
        database.chunkDao.deleteChunks(bookId)
        // The rows and the rendered WAVs go together. Dropping only the rows
        // leaves hundreds of megabytes on disk keyed to a book that no longer
        // exists, which nothing in the app can then reach or delete.
        // Chapter rows have no FK to their audiobook, so they go first, by book.
        database.audiobookDao.deleteChaptersForBook(bookId)
        database.audiobookDao.deleteForBook(bookId)
        audiobookStorage.deleteBook(bookId)
        database.chatMessageDao.deleteForBook(bookId)
        database.novelEntityDao.deleteRelationships(bookId)
        database.novelEntityDao.deleteMentions(bookId)
        database.novelEntityDao.deleteEntities(bookId)
        if (_progress.value?.bookId == bookId) _progress.value = null
    }

    /**
     * Detects the book's genres from the opening slice of its extracted text
     * and writes them straight to the book row.
     *
     * Wrapped tight on purpose: detection is a bonus feature, and any failure
     * in it — no model, a Room hiccup, anything — must leave the analysis run
     * untouched. Cancellation still propagates; stopping an analysis is not a
     * genre failure to swallow.
     */
    private suspend fun detectAndPersistGenres(bookId: Int, context: AnalysisContext) {
        try {
            val sample = buildString {
                for (paragraph in context.paragraphs()) {
                    append(paragraph.text).append('\n')
                    if (length >= GENRE_SAMPLE_CHARS) break
                }
            }.take(GENRE_SAMPLE_CHARS)

            val genres = genreDetector.detect(sample)
            if (genres.isEmpty()) return

            database.bookDao.updateGenres(bookId, stringListConverter.fromStringList(genres))
            logI("GenreDetect", "Genres for [$bookId]: $genres")
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            logE("GenreDetect", "Genre detection failed for [$bookId]; continuing: ${error.message}")
        }
    }

    private suspend fun markStage(
        bookId: Int,
        stage: AnalysisStage,
        status: AnalysisStatus,
        completed: Int,
        total: Int,
        error: String?
    ) {
        database.analysisDao.upsertStage(
            AnalysisStageEntity(
                bookId = bookId,
                stage = stage.name,
                status = status.name,
                completedItems = completed,
                totalItems = total,
                error = error,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private companion object {
        const val PERSIST_INTERVAL_MS = 1_000L

        /** Opening slice handed to genre detection, not the whole novel. */
        const val GENRE_SAMPLE_CHARS = 40_000
    }
}
