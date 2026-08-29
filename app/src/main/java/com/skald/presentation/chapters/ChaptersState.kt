/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.chapters

import androidx.compose.runtime.Immutable
import com.skald.domain.model.analysis.AnalysisProgress
import com.skald.domain.model.analysis.BookChapter
import com.skald.domain.model.library.Book

/** A chapter plus the part of it the reader has got through. */
@Immutable
data class ChapterListItem(
    val chapter: BookChapter,
    val readProgress: Float,
    /** Why the chapter matched the current query, when there is one. */
    val matchSnippet: String? = null,
    val semanticMatch: Boolean = false
)

@Immutable
data class ChaptersState(
    val book: Book = Book.default,
    val chapters: List<ChapterListItem> = emptyList(),
    val query: String = "",
    val searching: Boolean = false,
    val loading: Boolean = true,
    val progress: AnalysisProgress? = null,
    /** False until the stored progress has been read at least once. */
    val progressLoaded: Boolean = false,
    /** Whether this book is shelved from an online catalog and so has a Catalog tab. */
    val hasOnlineSource: Boolean = false
)
