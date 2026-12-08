/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.skald.presentation.library.model.SelectableBook
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.common.data.ScrollbarData

@Composable
fun LibraryListLayout(
    books: List<SelectableBook>,
    header: (@Composable () -> Unit)? = null,
    itemContent: @Composable (book: SelectableBook) -> Unit
) {
    LazyColumnWithScrollbar(
        modifier = Modifier.fillMaxSize(),
        scrollbarSettings = ScrollbarData.primaryScrollbar,
        contentPadding = LibraryContentPadding
    ) {
        // Optional leading item (the resume card), scrolling with the list.
        if (header != null) {
            item(key = "library-header") {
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

/**
 * The floating companion pill sits over the bottom-end of the tab content (74 dp footprint +
 * 12 dp margin), so the last row needs that much room to scroll clear of it.
 */
internal val LibraryContentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 96.dp)
