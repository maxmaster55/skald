/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.library

import androidx.compose.runtime.Composable
import com.skald.presentation.library.model.LibraryLayout
import com.skald.presentation.library.model.SelectableBook

@Composable
fun LibraryLayout(
    books: List<SelectableBook>,
    layout: LibraryLayout,
    gridSize: Int,
    autoGridSize: Boolean,
    header: (@Composable () -> Unit)? = null,
    itemContent: @Composable (book: SelectableBook) -> Unit
) {
    when (layout) {
        LibraryLayout.LIST -> {
            LibraryListLayout(
                books = books,
                header = header,
                itemContent = itemContent
            )
        }

        LibraryLayout.GRID -> {
            LibraryGridLayout(
                books = books,
                gridSize = gridSize,
                autoGridSize = autoGridSize,
                header = header,
                itemContent = itemContent
            )
        }
    }
}