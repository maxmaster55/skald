/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.model.analysis

import androidx.compose.runtime.Immutable

/** The colours offered in the selection toolbar. Stored by name, not by ARGB,
 *  so a highlight keeps meaning its colour when the theme changes. */
enum class HighlightStyle { YELLOW, GREEN, BLUE, PINK, UNDERLINE }

/**
 * A user's highlight or saved quote.
 *
 * Anchored by offsets, not by text: [readerIndex] plus [startInParagraph] and
 * [endInParagraph] locate the span exactly, and re-render identically every time
 * the book is opened. [selectedText] is kept as well, but for display and search
 * rather than for finding the span again — matching on text alone would light up
 * every other occurrence of the same sentence.
 */
@Immutable
data class Highlight(
    val id: Long = 0,
    val bookId: Int,
    val chapterId: Long = -1,
    val chapterIndex: Int = -1,

    /** Index of the paragraph in the reader's parsed text list. */
    val readerIndex: Int,
    /**
     * Last paragraph the selection reaches. Equal to [readerIndex] for the common
     * case; larger when the user dragged across a paragraph break, which is why
     * it is stored rather than assumed.
     */
    val endReaderIndex: Int = readerIndex,
    val startInParagraph: Int,
    val endInParagraph: Int,

    /** Offsets into the flattened novel text, when known (-1 before analysis). */
    val startOffset: Int = -1,
    val endOffset: Int = -1,

    val selectedText: String,
    val note: String? = null,
    val style: HighlightStyle = HighlightStyle.YELLOW,
    /** Quotes appear in search under the Quotes filter; plain highlights do not. */
    val isQuote: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    /**
     * The highlighted range within one paragraph of the span, or null if that
     * paragraph is not part of it. Middle paragraphs of a multi-paragraph
     * selection are highlighted whole.
     */
    fun rangeIn(readerIndex: Int, paragraphLength: Int): IntRange? = when {
        readerIndex < this.readerIndex || readerIndex > endReaderIndex -> null
        this.readerIndex == endReaderIndex ->
            startInParagraph until endInParagraph.coerceAtMost(paragraphLength)

        readerIndex == this.readerIndex -> startInParagraph until paragraphLength
        readerIndex == endReaderIndex -> 0 until endInParagraph.coerceAtMost(paragraphLength)
        else -> 0 until paragraphLength
    }?.takeIf { !it.isEmpty() }
}
