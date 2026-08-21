/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.repository

import android.app.Application
import com.skald.data.analysis.EmbeddingEngineProvider
import com.skald.data.analysis.NovelAnalyzer
import com.skald.data.analysis.service.NovelAnalysisService
import com.skald.data.local.dto.ChapterEntity
import com.skald.data.local.dto.HighlightEntity
import com.skald.data.local.room.BookDatabase
import com.skald.data.tts.service.ModelDownloadService
import com.skald.domain.model.analysis.AnalysisProgress
import com.skald.domain.model.analysis.AnalysisStage
import com.skald.domain.model.analysis.AnalysisStatus
import com.skald.domain.model.analysis.BookChapter
import com.skald.domain.model.analysis.CharacterImage
import com.skald.domain.model.analysis.CharacterImportance
import com.skald.domain.model.analysis.ImageStatus
import com.skald.domain.model.analysis.EntityRelationship
import com.skald.domain.model.analysis.EntityType
import com.skald.domain.model.analysis.Highlight
import com.skald.domain.model.analysis.HighlightStyle
import com.skald.domain.model.analysis.NovelEntity
import com.skald.domain.repository.AnalysisRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AnalysisRepositoryImpl @Inject constructor(
    private val application: Application,
    private val database: BookDatabase,
    private val analyzer: NovelAnalyzer,
    private val embeddings: EmbeddingEngineProvider
) : AnalysisRepository {
    /** Process-start resume is a DB preflight, not an unconditional FGS launch. */
    private val resumeScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate
    )

    /**
     * The stored record is the source of truth, but it is only written once a
     * second — merging the analyzer's live flow on top gives the UI a smooth
     * counter without a database write per item.
     */
    /**
     * Progress for one book, with the database as the authority.
     *
     * The stored row decides *what state the analysis is in*; the analyzer's
     * in-memory flow only refines the counters inside that state, and only while
     * the two agree about which stage is running. That ordering matters: this
     * used to prefer the live value outright, so a single stale snapshot — left
     * behind by a cancelled run, or by a book that finished while a screen was
     * open — outranked the database and kept claiming the analysis was still
     * going, or had never happened, until the process restarted and emptied the
     * singleton. The persisted row cannot go stale that way, because it is
     * written by the same transaction that does the work.
     *
     * Emitting `null` means one specific thing here: no analysis record exists
     * for this book. It never means "not loaded yet".
     */
    override fun observeProgress(bookId: Int): Flow<AnalysisProgress?> =
        database.analysisDao.observeAnalysis(bookId)
            .combine(analyzer.progress) { stored, live ->
                val persisted = stored?.toProgress() ?: return@combine null

                val refines = live != null &&
                    live.bookId == bookId &&
                    live.stage == persisted.stage &&
                    persisted.status == AnalysisStatus.RUNNING

                if (refines) {
                    persisted.copy(
                        completedItems = live.completedItems,
                        totalItems = live.totalItems,
                        currentItem = live.currentItem
                    )
                } else {
                    persisted
                }
            }
            // The analyzer reports per item; without this the UI recomposes
            // hundreds of times a stage for values that render identically.
            .distinctUntilChanged()

    override suspend fun getProgress(bookId: Int): AnalysisProgress? = withContext(Dispatchers.IO) {
        database.analysisDao.getAnalysis(bookId)?.toProgress()
    }

    override fun requestAnalysis(bookId: Int, force: Boolean) {
        NovelAnalysisService.analyze(application, bookId, force)
    }

    override fun resumeUnfinished() {
        resumeScope.launch {
            val unfinished = withContext(Dispatchers.IO) {
                database.analysisDao.getUnfinishedAnalyses().isNotEmpty()
            }
            if (unfinished) {
                NovelAnalysisService.resumeAll(application)
            }
        }
    }

    override fun cancelAnalysis(bookId: Int) {
        NovelAnalysisService.cancel(application, bookId)
    }

    override suspend fun invalidateEmbeddings() = withContext(Dispatchers.IO) {
        val dao = database.analysisDao

        // Any book with chunks needs re-indexing under the new engine id.
        database.bookDao.searchBooks("").forEach { book ->
            if (database.chunkDao.countChunks(book.id) == 0) return@forEach

            // Drop the stage's DONE marker so the pipeline runs it again...
            dao.upsertStage(
                com.skald.data.local.dto.AnalysisStageEntity(
                    bookId = book.id,
                    stage = AnalysisStage.EMBEDDING.name,
                    status = AnalysisStatus.PENDING.name,
                    completedItems = 0,
                    totalItems = 0,
                    error = null,
                    updatedAt = System.currentTimeMillis()
                )
            )
            // ...and take the book out of COMPLETE, or resumeUnfinished skips it.
            dao.getAnalysis(book.id)?.let { analysis ->
                dao.upsertAnalysis(
                    analysis.copy(
                        stage = AnalysisStage.EMBEDDING.name,
                        status = AnalysisStatus.PENDING.name,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
        resumeUnfinished()
    }

    override fun refetchMetadata(bookId: Int) {
        // Clearing the stage marker is enough: the pipeline resumes at the first
        // stage that is not DONE, and everything after it is already DONE so
        // nothing else is redone.
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            database.analysisDao.upsertStage(
                com.skald.data.local.dto.AnalysisStageEntity(
                    bookId = bookId,
                    stage = AnalysisStage.METADATA_LOOKUP.name,
                    status = AnalysisStatus.PENDING.name,
                    completedItems = 0,
                    totalItems = 0,
                    error = null,
                    updatedAt = System.currentTimeMillis()
                )
            )
            database.analysisDao.getAnalysis(bookId)?.let { analysis ->
                database.analysisDao.upsertAnalysis(
                    analysis.copy(
                        stage = AnalysisStage.METADATA_LOOKUP.name,
                        status = AnalysisStatus.PENDING.name,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
            requestAnalysis(bookId)
        }
    }

    override fun isSemanticSearchModelInstalled(): Boolean =
        embeddings.isSemanticModelInstalled()

    override fun downloadSemanticSearchModel() {
        ModelDownloadService.downloadSearchModel(application)
    }

    override fun observeChapters(bookId: Int): Flow<List<BookChapter>> =
        database.analysisDao.observeChapters(bookId).map { list -> list.map { it.toChapter() } }

    override suspend fun getChapters(bookId: Int): List<BookChapter> = withContext(Dispatchers.IO) {
        database.analysisDao.getChapters(bookId).map { it.toChapter() }
    }

    override suspend fun getEntities(bookId: Int): List<NovelEntity> = withContext(Dispatchers.IO) {
        database.novelEntityDao.getEntities(bookId).map { entity ->
            NovelEntity(
                id = entity.id,
                bookId = entity.bookId,
                type = runCatching { EntityType.valueOf(entity.type) }.getOrDefault(EntityType.OTHER),
                name = entity.name,
                aliases = entity.aliases.split('|').filter { it.isNotBlank() },
                description = entity.description,
                gender = entity.gender,
                mentionCount = entity.mentionCount,
                firstChapterIndex = entity.firstChapterIndex,
                lastChapterIndex = entity.lastChapterIndex,
                source = entity.source,
                importance = runCatching { CharacterImportance.valueOf(entity.importance) }
                    .getOrDefault(CharacterImportance.UNKNOWN),
                image = CharacterImage(
                    imageUrl = entity.imageUrl,
                    sourceUrl = entity.imageSourceUrl,
                    sourceName = entity.imageSourceName,
                    thumbnailUrl = entity.imageThumbnailUrl,
                    searchedAt = entity.imageSearchedAt,
                    status = runCatching { ImageStatus.valueOf(entity.imageStatus) }
                        .getOrDefault(ImageStatus.PENDING),
                    userSelected = entity.imageUserSelected
                )
            )
        }
    }

    override suspend fun getRelationships(bookId: Int): List<EntityRelationship> =
        withContext(Dispatchers.IO) {
            val names = database.novelEntityDao.getEntities(bookId).associate { it.id to it.name }
            database.novelEntityDao.getRelationships(bookId).map { relationship ->
                EntityRelationship(
                    id = relationship.id,
                    bookId = relationship.bookId,
                    sourceEntityId = relationship.sourceEntityId,
                    targetEntityId = relationship.targetEntityId,
                    sourceName = names[relationship.sourceEntityId].orEmpty(),
                    targetName = names[relationship.targetEntityId].orEmpty(),
                    kind = relationship.kind,
                    weight = relationship.weight,
                    evidenceChunkId = relationship.evidenceChunkId
                )
            }
        }

    override suspend fun clearAnalysis(bookId: Int) = withContext(Dispatchers.IO) {
        analyzer.clear(bookId)
        database.highlightDao.deleteForBook(bookId)
    }

    override fun observeHighlights(bookId: Int): Flow<List<Highlight>> =
        database.highlightDao.observeHighlights(bookId).map { list -> list.map { it.toHighlight() } }

    override suspend fun saveHighlight(highlight: Highlight): Long = withContext(Dispatchers.IO) {
        database.highlightDao.upsert(highlight.toEntity())
    }

    override suspend fun deleteHighlight(id: Long) = withContext(Dispatchers.IO) {
        database.highlightDao.deleteById(id)
    }

    override suspend fun getQuotes(bookId: Int): List<Highlight> = withContext(Dispatchers.IO) {
        database.highlightDao.getQuotes(bookId).map { it.toHighlight() }
    }
}

/* ---- mapping, kept next to its only consumer rather than in a mapper class ---- */

private fun com.skald.data.local.dto.BookAnalysisEntity.toProgress() = AnalysisProgress(
    bookId = bookId,
    stage = runCatching { AnalysisStage.valueOf(stage) }.getOrDefault(AnalysisStage.IMPORT),
    status = runCatching { AnalysisStatus.valueOf(status) }.getOrDefault(AnalysisStatus.PENDING),
    currentItem = currentItem,
    completedItems = completedItems,
    totalItems = totalItems,
    error = error,
    attempt = attempt,
    updatedAt = updatedAt
)

private fun ChapterEntity.toChapter() = BookChapter(
    id = id,
    bookId = bookId,
    index = index,
    title = title,
    nested = nested,
    startOffset = startOffset,
    endOffset = endOffset,
    readerIndex = readerIndex,
    readerLength = readerLength,
    wordCount = wordCount,
    analysisStatus = runCatching { AnalysisStatus.valueOf(analysisStatus) }
        .getOrDefault(AnalysisStatus.PENDING)
)

private fun HighlightEntity.toHighlight() = Highlight(
    id = id,
    bookId = bookId,
    chapterId = chapterId,
    chapterIndex = chapterIndex,
    readerIndex = readerIndex,
    endReaderIndex = endReaderIndex,
    startInParagraph = startInParagraph,
    endInParagraph = endInParagraph,
    startOffset = startOffset,
    endOffset = endOffset,
    selectedText = selectedText,
    note = note,
    style = runCatching { HighlightStyle.valueOf(style) }.getOrDefault(HighlightStyle.YELLOW),
    isQuote = isQuote,
    createdAt = createdAt
)

private fun Highlight.toEntity() = HighlightEntity(
    id = id,
    bookId = bookId,
    chapterId = chapterId,
    chapterIndex = chapterIndex,
    readerIndex = readerIndex,
    endReaderIndex = endReaderIndex,
    startInParagraph = startInParagraph,
    endInParagraph = endInParagraph,
    startOffset = startOffset,
    endOffset = endOffset,
    selectedText = selectedText,
    note = note,
    style = style.name,
    isQuote = isQuote,
    createdAt = createdAt
)
