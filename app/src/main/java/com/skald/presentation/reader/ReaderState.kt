/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.reader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Immutable
import com.skald.core.BottomSheet
import com.skald.core.Drawer
import com.skald.domain.model.analysis.Highlight
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.model.reader.ReaderText.Chapter
import com.skald.presentation.reader.model.Checkpoint

@Immutable
data class ReaderState(
    val book: Book = Book.default,
    val text: List<ReaderText> = emptyList(),
    val listState: LazyListState = LazyListState(),

    /** One-shot open-at target from a chapter or search result; -1 restores. */
    val startReaderIndex: Int = -1,

    val currentChapter: Chapter? = null,
    val currentChapterProgress: Float = 0f,

    /** The text's load lifecycle; the only source of loading/empty/error. */
    val phase: ReaderPhase = ReaderPhase.Loading,

    val showMenu: Boolean = false,
    val checkpoints: List<Checkpoint> = emptyList(),
    val lockMenu: Boolean = false,

    /** Persisted highlights for this book, re-applied every time it is opened. */
    val highlights: List<Highlight> = emptyList(),
    /** The highlight whose sheet is open, if any. */
    val activeHighlight: Highlight? = null,
    val askAi: AskAiState? = null,

    val bottomSheet: BottomSheet? = null,
    val drawer: Drawer? = null
)

/** A question about a selected passage, and the model's answer to it. */
@Immutable
data class AskAiState(
    val passage: String,
    val question: String = "",
    val answer: String? = null,
    val loading: Boolean = false,
    val available: Boolean = true
)