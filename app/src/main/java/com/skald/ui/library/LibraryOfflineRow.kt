/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.presentation.library.model.SelectableBook
import com.skald.ui.common.components.common.AsyncCoverImage
import com.skald.ui.common.components.common.StyledText

/**
 * The books that can be read with the network off, and how much of each is
 * actually on disk.
 *
 * A shelved web novel looks identical to a fully downloaded one in the grid,
 * so this is the only place that answers "what can I read on the train".
 * Renders nothing when nothing has been downloaded.
 */
@Composable
fun LibraryOfflineRow(
    books: List<SelectableBook>,
    offlineCounts: Map<Int, Int>,
    navigateToBookInfo: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val offline = remember(books, offlineCounts) {
        books.filter { (offlineCounts[it.data.id] ?: 0) > 0 }
    }
    if (offline.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth()) {
        StyledText(
            text = stringResource(R.string.library_available_offline),
            style = MaterialTheme.typography.titleSmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(offline, key = { it.data.id }) { book ->
                // 74dp fit the cover but not the words under it: real novel
                // titles and four-digit chapter counts both ellipsised on the
                // first device this shipped to ("Shadow …" / "1581 cha…").
                Column(
                    modifier = Modifier
                        .width(104.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { navigateToBookInfo(book.data.id) }
                        .padding(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.68f)
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        val cover = book.data.coverImage
                        if (cover != null) {
                            AsyncCoverImage(
                                uri = cover,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Image,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    // Two lines: series titles ("Shadow Slave, Book 1") are the
                    // norm here, and one line cuts every one of them.
                    StyledText(
                        text = book.data.title,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val chapters = offlineCounts[book.data.id] ?: 0
                    StyledText(
                        text = pluralStringResource(
                            R.plurals.library_offline_chapters,
                            chapters,
                            chapters
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.primary
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}
