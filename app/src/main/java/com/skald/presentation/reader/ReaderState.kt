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
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.model.reader.ReaderText.Chapter
import com.skald.presentation.reader.model.Checkpoint

@Immutable
data class ReaderState(
    val book: Book = Book.default,
    val text: List<ReaderText> = emptyList(),
    val listState: LazyListState = LazyListState(),

    val currentChapter: Chapter? = null,
    val currentChapterProgress: Float = 0f,

    val errorMessage: UIText? = null,
    val isLoading: Boolean = true,

    val showMenu: Boolean = false,
    val checkpoints: List<Checkpoint> = emptyList(),
    val lockMenu: Boolean = false,

    val bottomSheet: BottomSheet? = null,
    val drawer: Drawer? = null
)