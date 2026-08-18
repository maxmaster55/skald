/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.model.analysis

import androidx.compose.runtime.Immutable

/**
 * A stored chapter of a book.
 *
 * Deliberately does *not* carry the chapter's text. The book file is the source
 * of truth for prose and the reader already re-parses it on open, so a second
 * full copy in SQLite would double storage for every book on the device for no
 * benefit. What is stored instead is enough to find the text again:
 * [startOffset]/[endOffset] into the flattened novel text, and [readerIndex] —
 * the position in the reader's own `List<ReaderText>` — so tapping a chapter can
 * jump straight there without a search.
 */
@Immutable
data class BookChapter(
    val id: Long = 0,
    val bookId: Int,
    val index: Int,
    val title: String,
    val nested: Boolean = false,

    /** Character offsets into the flattened novel text. */
    val startOffset: Int,
    val endOffset: Int,

    /** Index of this chapter's heading in the reader's parsed text list. */
    val readerIndex: Int,
    /** Number of reader items (paragraphs, images…) the chapter spans. */
    val readerLength: Int,

    val wordCount: Int,
    val analysisStatus: AnalysisStatus = AnalysisStatus.PENDING
) {
    val charCount: Int get() = endOffset - startOffset
}
