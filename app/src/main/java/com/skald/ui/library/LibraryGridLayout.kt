/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.skald.presentation.library.model.SelectableBook
import com.skald.ui.common.components.common.LazyVerticalGridWithScrollbar
import com.skald.ui.common.data.ScrollbarData

@Composable
fun LibraryGridLayout(
    books: List<SelectableBook>,
    gridSize: Int,
    autoGridSize: Boolean,
    header: (@Composable () -> Unit)? = null,
    itemContent: @Composable (book: SelectableBook) -> Unit
) {
    LazyVerticalGridWithScrollbar(
        columns = if (autoGridSize) GridCells.Adaptive(120.dp)
        else GridCells.Fixed(gridSize.coerceAtLeast(1)),
        modifier = Modifier.fillMaxSize(),
        scrollbarSettings = ScrollbarData.primaryScrollbar,
        contentPadding = LibraryContentPadding
    ) {
        // Optional full-width leading item (the resume card): rendered inside
        // the scrolling container so it scrolls away with the content instead
        // of staying pinned above the grid.
        if (header != null) {
            item(key = "library-header", span = { GridItemSpan(maxLineSpan) }) {
                header()
            }
        }
        items(
            books,
            key = { it.data.id }
        ) { book ->
            Box(modifier = Modifier.animateItem()) {
                itemContent(book)
            }
        }
    }
}