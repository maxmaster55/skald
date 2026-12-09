/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import com.skald.core.log.logI
import com.skald.data.analysis.AnalysisContext
import com.skald.data.local.dto.ChapterEntity
import com.skald.data.local.dto.ChunkEntity
import com.skald.domain.analysis.AnalysisStageRunner
import com.skald.domain.analysis.ChapterDetector
import com.skald.domain.analysis.StageProgress
import com.skald.domain.analysis.TextChunker
import com.skald.domain.model.analysis.AnalysisStage
import com.skald.domain.model.analysis.AnalysisStatus
import com.skald.domain.model.reader.ReaderText
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

private const val TAG = "ChapterDetection"

/**
 * Turns the parsed book into stored chapters and retrievable passages.
 *
 * Two sources of chapters, tried in that order:
 *
 *  1. **The file's own structure.** EPUB, FB2 and HTML carry a table of contents
 *     and the existing parsers already surface it as `ReaderText.Chapter`. When
 *     it is there it is authoritative — the author's chapter list beats anything
 *     inferred from the prose.
 *  2. **Pattern matching over the text.** Plain TXT has no structure at all and
 *     the TXT parser emits a single chapter for the whole book, so a novel
 *     imported that way is one 300,000-character "chapter" until
 *     [ChapterDetector] reads the headings out of it.
 *
 * No model is involved in either path, which is the point: chapter headings are
 * conventional enough that a regex beats inference on both accuracy and battery.
 *
 * The stage also writes the chunk index, because chunk boundaries are chapter
 * boundaries and computing them twice would mean two passes over the whole book.
 * Chunks are what keyword search runs on, so search starts working here — before
 * any embedding has been generated.
 */
class ChapterDetectionStage : AnalysisStageRunner<AnalysisContext> {

    override val stage = AnalysisStage.CHAPTER_DETECTION

    override suspend fun run(context: AnalysisContext, report: suspend (StageProgress) -> Unit) {
        val paragraphs = context.paragraphs()
        val readerText = context.readerText()
        val dao = context.database.analysisDao
        val chunkDao = context.database.chunkDao

        // Re-running replaces rather than appends: a partially written chapter
        // list from an interrupted run must not survive alongside the new one.
        dao.deleteChapters(context.bookId)
        // Embeddings are keyed by chunk id, so dropping chunks without dropping
        // their vectors orphans one row per chunk — thousands of stale float
        // arrays per re-analysis, invisible and never collected.
        chunkDao.deleteEmbeddings(context.bookId)
        chunkDao.deleteChunks(context.bookId)

        val boundaries = parsedChapters(readerText, paragraphs)
            .takeIf { it.size >= 2 }
            ?: detectedChapters(paragraphs)

        report(StageProgress(0, boundaries.size))

        val chapterEntities = boundaries.mapIndexed { index, boundary ->
            ChapterEntity(
                bookId = context.bookId,
                index = index,
                title = boundary.title,
                nested = boundary.nested,
                startOffset = boundary.startOffset,
                endOffset = boundary.endOffset,
                readerIndex = boundary.readerIndex,
                readerLength = boundary.readerLength,
                wordCount = boundary.wordCount,
                analysisStatus = AnalysisStatus.PENDING.name
            )
        }
        dao.insertChapters(chapterEntities)

        // Ids are assigned on insert, so read them back to hang chunks off them.
        val stored = dao.getChapters(context.bookId)
        logI(TAG, "Stored ${stored.size} chapters for book ${context.bookId}.")

        stored.forEachIndexed { position, chapter ->
            coroutineContext.ensureActive()

            val within = paragraphs.filter {
                it.startOffset >= chapter.startOffset && it.endOffset <= chapter.endOffset
            }
            val chunks = TextChunker.chunk(within)

            chunkDao.insertChunks(
                chunks.mapIndexed { chunkIndex, chunk ->
                    ChunkEntity(
                        bookId = context.bookId,
                        chapterId = chapter.id,
                        chapterIndex = chapter.index,
                        index = chunkIndex,
                        startOffset = chunk.startOffset,
                        endOffset = chunk.endOffset,
                        readerIndex = chunk.readerIndex,
                        text = chunk.text,
                        wordCount = chunk.wordCount
                    )
                }
            )
            dao.setChapterStatus(chapter.id, AnalysisStatus.DONE.name)
            report(StageProgress(position + 1, stored.size, chapter.title))
        }
    }

    private data class Boundary(
        val title: String,
        val nested: Boolean,
        val startOffset: Int,
        val endOffset: Int,
        val readerIndex: Int,
        val readerLength: Int,
        val wordCount: Int
    )

    /** Chapters the file itself declared, as surfaced by the format parsers. */
    private fun parsedChapters(
        readerText: List<ReaderText>,
        paragraphs: List<TextChunker.Paragraph>
    ): List<Boundary> {
        val headingIndices = readerText.mapIndexedNotNull { index, entry ->
            if (entry is ReaderText.Chapter) index to entry else null
        }
        if (headingIndices.isEmpty()) return emptyList()

        val lastOffset = paragraphs.lastOrNull()?.endOffset ?: 0
        // A blank heading has no paragraph of its own, so look up the first
        // paragraph at or after it; an exact-key miss used to mean offset 0.
        val readerIndices = paragraphs.map { it.readerIndex }
        fun offsetAtOrAfter(readerIndex: Int): Int {
            val found = readerIndices.binarySearch(readerIndex)
            val at = if (found >= 0) found else -found - 1
            return paragraphs.getOrNull(at)?.startOffset ?: lastOffset
        }

        return headingIndices.mapIndexed { position, (readerIndex, chapter) ->
            val nextReaderIndex = headingIndices.getOrNull(position + 1)?.first
            val start = offsetAtOrAfter(readerIndex)
            val end = nextReaderIndex?.let { offsetAtOrAfter(it) } ?: lastOffset

            Boundary(
                title = chapter.title.ifBlank { "Chapter ${position + 1}" },
                nested = chapter.nested,
                startOffset = start,
                endOffset = end,
                readerIndex = readerIndex,
                readerLength = (nextReaderIndex ?: readerText.size) - readerIndex,
                wordCount = wordsBetween(paragraphs, start, end)
            )
        }
    }

    /** Chapters read out of unstructured prose. */
    private fun detectedChapters(paragraphs: List<TextChunker.Paragraph>): List<Boundary> {
        val headings = ChapterDetector.detect(paragraphs.map { it.text })
        val lastOffset = paragraphs.lastOrNull()?.endOffset ?: 0

        // Nothing recognisable: one chapter covering the book is still better
        // than none, because the reader and the chunker both key off chapters.
        if (headings.size < 2) {
            return listOf(
                Boundary(
                    title = "",
                    nested = false,
                    startOffset = 0,
                    endOffset = lastOffset,
                    readerIndex = paragraphs.firstOrNull()?.readerIndex ?: 0,
                    readerLength = paragraphs.size,
                    wordCount = wordsBetween(paragraphs, 0, lastOffset)
                )
            )
        }

        return headings.mapIndexed { position, heading ->
            val paragraph = paragraphs[heading.lineIndex]
            val nextLine = headings.getOrNull(position + 1)?.lineIndex
            val end = nextLine?.let { paragraphs[it].startOffset } ?: lastOffset

            Boundary(
                title = heading.title,
                nested = false,
                startOffset = paragraph.startOffset,
                endOffset = end,
                readerIndex = paragraph.readerIndex,
                readerLength = (nextLine ?: paragraphs.size) - heading.lineIndex,
                wordCount = wordsBetween(paragraphs, paragraph.startOffset, end)
            )
        }
    }

    private fun wordsBetween(
        paragraphs: List<TextChunker.Paragraph>,
        start: Int,
        end: Int
    ): Int = paragraphs
        .filter { it.startOffset >= start && it.endOffset <= end }
        .sumOf { paragraph -> paragraph.text.split(WHITESPACE).count { it.isNotBlank() } }

    private companion object {
        val WHITESPACE = Regex("\\s+")
    }
}
