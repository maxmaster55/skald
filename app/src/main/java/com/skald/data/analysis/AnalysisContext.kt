/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis

import com.skald.data.local.room.BookDatabase
import com.skald.domain.analysis.TextChunker
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.repository.BookRepository

/**
 * The working set one book's analysis run shares between its stages.
 *
 * The expensive thing in this pipeline is parsing the book — an EPUB is a zip of
 * XHTML, a PDF is worse — so it happens once here and every stage borrows the
 * result. It is also the only large object held, and it is dropped by [release]
 * the moment the run ends, which is what keeps a 900-page novel from sitting in
 * memory behind a finished notification.
 *
 * Paragraph offsets are computed once alongside it: every later stage speaks in
 * character offsets into the novel, and deriving them twice is how the reader
 * and the search index would drift apart.
 */
class AnalysisContext(
    val book: Book,
    val database: BookDatabase,
    private val bookRepository: BookRepository
) {

    val bookId: Int get() = book.id

    private var text: List<ReaderText>? = null
    private var paragraphCache: List<TextChunker.Paragraph>? = null

    var totalCharacters: Int = 0
        private set
    var totalWords: Int = 0
        private set

    /** The parsed book, loaded on first use and shared for the rest of the run. */
    suspend fun readerText(): List<ReaderText> {
        text?.let { return it }
        // Logged, not silently swallowed: every parse failure used to surface
        // as the same "No text could be extracted" with the actual reason —
        // unreadable file, unsupported format, a parser bailing — discarded
        // here, which made a genuine bug indistinguishable from an empty book.
        val parsed = bookRepository.getText(bookId).getOrElse { failure ->
            com.skald.core.log.logE(
                "AnalysisContext",
                "Could not read text for book [$bookId]: ${failure.message}"
            )
            emptyList()
        }
        text = parsed
        return parsed
    }

    /**
     * Every prose block with its offsets into the flattened novel.
     *
     * "Flattened" means blocks joined by a single newline, and that definition is
     * the contract the whole feature depends on: chapters, chunks, mentions and
     * highlights all index into the same imaginary string, so an offset from one
     * stage is meaningful to all the others.
     */
    suspend fun paragraphs(): List<TextChunker.Paragraph> {
        paragraphCache?.let { return it }

        val out = mutableListOf<TextChunker.Paragraph>()
        var offset = 0
        var words = 0

        readerText().forEachIndexed { index, entry ->
            val line = when (entry) {
                is ReaderText.Text -> entry.line.text
                is ReaderText.Chapter -> entry.title
                else -> null
            } ?: return@forEachIndexed

            // Deliberately used verbatim, not re-cleaned: the reader renders
            // exactly this string, and a highlight's offset is an index into it.
            // Trimming here would shift every anchor by the leading whitespace.
            val clean = line
            if (clean.isBlank()) return@forEachIndexed

            out.add(
                TextChunker.Paragraph(
                    readerIndex = index,
                    startOffset = offset,
                    endOffset = offset + clean.length,
                    text = clean
                )
            )
            offset += clean.length + 1 // the joining newline
            words += clean.split(WHITESPACE).count { it.isNotBlank() }
        }

        totalCharacters = offset
        totalWords = words
        paragraphCache = out
        return out
    }

    /** Drop the parsed book. Called when the run ends, successfully or not. */
    fun release() {
        text = null
        paragraphCache = null
    }

    private companion object {
        val WHITESPACE = Regex("\\s+")
    }
}
