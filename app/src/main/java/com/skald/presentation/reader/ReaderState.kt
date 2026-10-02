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
import com.skald.core.ui.UIText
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

    val errorMessage: UIText? = null,
    val isLoading: Boolean = true,

    val showMenu: Boolean = false,
    val checkpoints: List<Checkpoint> = emptyList(),
    val lockMenu: Boolean = false,

    /** Persisted highlights for this book, re-applied every time it is opened. */
    val highlights: List<Highlight> = emptyList(),
    /** The highlight whose sheet is open, if any. */
    val activeHighlight: Highlight? = null,
    val askAi: AskAiState? = null,
    /** The "Previously on…" sheet, when open. */
    val recap: RecapState? = null,

    val bottomSheet: BottomSheet? = null,
    val drawer: Drawer? = null
)

/**
 * A "Previously on…" recap being shown.
 *
 * [daysAway] is set when the sheet opened by itself because the reader came
 * back after a break, and null when they asked for it.
 */
@Immutable
data class RecapState(
    val position: Int,
    val daysAway: Int? = null,
    val loading: Boolean = true,
    val recap: com.skald.data.recap.Recap? = null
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