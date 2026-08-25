/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.book_info

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.skald.presentation.book_info.OnlineChaptersModel
import com.skald.ui.common.components.common.StyledText

/** Chapters shown before the list asks to grow. */
private const val CHAPTERS_PAGE = 30

/**
 * The book's chapters, as the library sees them.
 *
 * Both states are on screen, because both are the question: what is on this
 * device, and what is still only online. Tapping a missing chapter downloads
 * it in place — the catalog screen is not the only door to the rest of a novel.
 *
 * Renders nothing for ordinary imported files, which have no online chapters.
 */
@Composable
fun BookInfoLayoutChapters(bookId: Int) {
    val model = hiltViewModel<OnlineChaptersModel>()
    val state by model.state.collectAsStateWithLifecycle()
    var shown by remember(bookId) { mutableIntStateOf(CHAPTERS_PAGE) }
    // Display order only — chapter.position (used for downloads) never changes.
    var descending by remember(bookId) { mutableStateOf(false) }

    LaunchedEffect(bookId) { model.init(bookId) }
    if (state.chapters.isEmpty()) return

    val ordered = remember(state.chapters, descending) {
        if (descending) state.chapters.asReversed() else state.chapters
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StyledText(
                text = stringResource(R.string.online_chapters_header),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { descending = !descending }) {
                Icon(
                    imageVector = if (descending) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                    contentDescription = stringResource(R.string.online_chapters_sort),
                    modifier = Modifier.size(18.dp)
                )
            }
            if (state.refreshing) {
                CircularProgressIndicator(Modifier.size(18.dp))
            } else {
                IconButton(onClick = model::refresh) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.online_chapters_refresh),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StyledText(
                text = stringResource(
                    R.string.online_chapters_downloaded_count,
                    state.downloaded,
                    state.chapters.size
                ),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.weight(1f)
            )
            if (state.missing.isNotEmpty()) {
                TextButton(
                    onClick = model::downloadMissing,
                    enabled = state.busy == null
                ) {
                    StyledText(text = stringResource(R.string.online_download_listed))
                }
            }
        }

        // A plain Column, not a LazyColumn: this sits inside the screen's own
        // scrolling list, and nesting a second scroller there is what makes a
        // list refuse to scroll at all.
        ordered.take(shown).forEachIndexed { rowIndex, chapter ->
            val fetching = chapter.position == state.busy
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (fetching) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent
                    )
                    .clickable(enabled = state.busy == null && !chapter.downloaded) {
                        model.download(chapter.position)
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    // The source's own title already carries the chapter
                    // number (e.g. "Chapter 12 ..."), so no separate badge.
                    StyledText(
                        text = chapter.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2
                    )
                    Spacer(Modifier.height(4.dp))
                    StyledText(
                        text = stringResource(
                            when {
                                fetching -> R.string.online_chapter_fetching
                                chapter.downloaded -> R.string.online_chapter_downloaded
                                else -> R.string.online_chapter_online_only
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = if (chapter.downloaded) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        ),
                        maxLines = 1
                    )
                }
                Spacer(Modifier.width(8.dp))
                when {
                    fetching -> CircularProgressIndicator(Modifier.size(18.dp))
                    chapter.downloaded -> Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    else -> IconButton(
                        onClick = { model.download(chapter.position) },
                        enabled = state.busy == null
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = stringResource(R.string.online_download_option),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            if (rowIndex < shown - 1 && rowIndex < ordered.lastIndex) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                )
            }
        }

        if (shown < state.chapters.size) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                TextButton(onClick = { shown += CHAPTERS_PAGE }) {
                    StyledText(text = stringResource(R.string.online_load_more))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}
