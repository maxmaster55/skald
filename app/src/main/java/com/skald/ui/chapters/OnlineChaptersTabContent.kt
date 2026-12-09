/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.chapters

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudDownload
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.skald.presentation.book_info.CatalogPhase
import com.skald.ui.states.SourceNotice
import com.skald.presentation.book_info.isRefreshing
import com.skald.ui.navigator.LocalNavigator
import com.skald.presentation.settings.BrowseSettingsScreen
import com.skald.presentation.book_info.OnlineChaptersModel
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.components.placeholder.EmptyPlaceholder

/**
 * The remote catalog view of the Chapters screen's "Catalog" tab: every chapter
 * the source has ever published, downloaded or not, with a tap-to-fetch on
 * whichever one is missing. A real [LazyColumn] now that this owns the whole
 * screen instead of sharing one with the book-info page — no more manual
 * "load more" paging standing in for virtualization.
 */
@Composable
fun OnlineChaptersTabContent(bookId: Int) {
    val model = hiltViewModel<OnlineChaptersModel>()
    val state by model.state.collectAsStateWithLifecycle()
    // Display order only — chapter.position (used for downloads) never changes.
    var descending by remember(bookId) { mutableStateOf(false) }

    LaunchedEffect(bookId) { model.init(bookId) }

    val ordered = remember(state.chapters, descending) {
        if (descending) state.chapters.asReversed() else state.chapters
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item(key = "catalog-header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StyledText(
                    text = if (state.chapters.isEmpty()) {
                        stringResource(R.string.online_chapters_header)
                    } else {
                        stringResource(
                            R.string.online_chapters_downloaded_count,
                            state.downloaded,
                            state.chapters.size
                        )
                    },
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.weight(1f)
                )
                if (state.downloading) {
                    TextButton(onClick = model::cancelDownload) {
                        StyledText(text = stringResource(R.string.stop))
                    }
                } else if (state.missing.isNotEmpty()) {
                    TextButton(onClick = model::downloadMissing) {
                        StyledText(text = stringResource(R.string.online_download_listed))
                    }
                }
                IconButton(onClick = { descending = !descending }) {
                    Icon(
                        imageVector = if (descending) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                        contentDescription = stringResource(R.string.online_chapters_sort),
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (state.catalog.isRefreshing) {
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
        }

        (state.catalog as? CatalogPhase.Failed ?: state.catalog as? CatalogPhase.SourceDisabled)?.let { notice ->
            item(key = "catalog-notice") {
                val navigator = LocalNavigator.current
                SourceNotice(
                    phase = notice,
                    onRetry = model::refresh,
                    onOpenSources = { navigator.push(BrowseSettingsScreen) },
                    onDismiss = model::dismissNotice,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }

        if (state.chapters.isEmpty()) {
            item(key = "catalog-empty") {
                EmptyPlaceholder(
                    modifier = Modifier.fillParentMaxSize(),
                    message = stringResource(
                        if (state.catalog.isRefreshing) R.string.online_chapters_refreshing
                        else R.string.online_chapters_empty
                    ),
                    icon = rememberVectorPainter(Icons.Outlined.CloudDownload)
                )
            }
        }

        items(ordered, key = { it.position }) { chapter ->
            val fetching = chapter.position == state.busy
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (fetching) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent
                    )
                    .clickable(enabled = !state.downloading && !chapter.downloaded) {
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
                        enabled = !state.downloading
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
            HorizontalDivider(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            )
        }
    }
}
