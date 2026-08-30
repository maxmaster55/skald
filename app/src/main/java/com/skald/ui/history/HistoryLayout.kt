/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.history

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.presentation.history.HistoryEvent
import com.skald.presentation.history.model.GroupedHistory
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.common.data.ScrollbarData
import com.skald.ui.settings.components.SettingsSubcategoryTitle
import com.skald.ui.theme.DefaultTransition
import com.skald.ui.theme.BookTitleStyle
import com.skald.ui.theme.SkaldSpacing
import com.skald.ui.common.components.common.AsyncCoverImage
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.components.listening.LivingBookmark
import com.skald.domain.model.history.History

@Composable
fun HistoryLayout(
    listState: LazyListState,
    history: List<GroupedHistory>,
    isLoading: Boolean,
    isRefreshing: Boolean,
    deleteHistoryEntry: (HistoryEvent.OnDeleteHistoryEntry) -> Unit,
    navigateToBookInfo: (HistoryEvent.OnNavigateToBookInfo) -> Unit,
    navigateToReader: (HistoryEvent.OnNavigateToReader) -> Unit,
) {
    DefaultTransition(visible = !isLoading) {
        val continueEntry = history.firstOrNull()?.history?.firstOrNull()
        val seenBooks = mutableSetOf<Int>().apply { continueEntry?.book?.id?.let(::add) }
        val recentGroups = history.mapNotNull { group ->
            val entries = group.history.filter { seenBooks.add(it.book.id) }
            group.copy(history = entries).takeIf { entries.isNotEmpty() }
        }
        LazyColumnWithScrollbar(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            scrollbarSettings = ScrollbarData.primaryScrollbar
        ) {
            item {
                Spacer(modifier = Modifier.height(12.dp))
            }

            continueEntry?.let { entry ->
                item(key = "continue-listening-${entry.book.id}") {
                    ContinueListeningCard(
                        entry = entry,
                        onContinue = {
                            navigateToReader(HistoryEvent.OnNavigateToReader(entry.book.id))
                        }
                    )
                    Spacer(Modifier.height(SkaldSpacing.section))
                    StyledText(
                        text = stringResource(R.string.recent_listening),
                        modifier = Modifier.padding(horizontal = SkaldSpacing.large),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Spacer(Modifier.height(SkaldSpacing.small))
                }
            }

            recentGroups.forEachIndexed { index, groupedHistory ->
                item(key = groupedHistory.title) {
                    if (index > 0) {
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    SettingsSubcategoryTitle(
                        modifier = Modifier.animateItem(),
                        title = when (groupedHistory.title) {
                            "today" -> stringResource(id = R.string.today)
                            "yesterday" -> stringResource(id = R.string.yesterday)
                            else -> groupedHistory.title
                        },
                        padding = 16.dp
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                }

                items(
                    groupedHistory.history,
                    key = { it.id }
                ) { historyEntry ->
                    HistoryItem(
                        historyEntry = historyEntry,
                        isRefreshing = isRefreshing,
                        onBodyClick = {
                            navigateToBookInfo(
                                HistoryEvent.OnNavigateToBookInfo(
                                    historyEntry.book.id
                                )
                            )
                        },
                        onTitleClick = {
                            navigateToReader(
                                HistoryEvent.OnNavigateToReader(
                                    historyEntry.book.id
                                )
                            )
                        },
                        onDeleteClick = {
                            deleteHistoryEntry(
                                HistoryEvent.OnDeleteHistoryEntry(
                                    history = historyEntry
                                )
                            )
                        }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ContinueListeningCard(entry: History, onContinue: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SkaldSpacing.large),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Row(
            modifier = Modifier.padding(SkaldSpacing.large),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .aspectRatio(2f / 3f)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                entry.book.coverImage?.let {
                    AsyncCoverImage(uri = it, modifier = Modifier.fillMaxSize())
                } ?: Icon(
                    imageVector = Icons.Default.Image,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp).align(Alignment.Center),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LivingBookmark(
                    progress = entry.book.progress,
                    modifier = Modifier.align(Alignment.CenterStart).height(112.dp)
                )
            }

            Spacer(Modifier.width(SkaldSpacing.large))
            Column(Modifier.weight(1f)) {
                StyledText(
                    text = entry.book.title,
                    style = BookTitleStyle.copy(color = MaterialTheme.colorScheme.onPrimaryContainer),
                    maxLines = 2
                )
                Spacer(Modifier.height(SkaldSpacing.xs))
                StyledText(
                    text = entry.book.author.asString(),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                    ),
                    maxLines = 1
                )
                Spacer(Modifier.height(SkaldSpacing.medium))
                Button(onClick = onContinue) {
                    Icon(Icons.Default.Headphones, contentDescription = null)
                    Spacer(Modifier.width(SkaldSpacing.small))
                    StyledText(stringResource(R.string.continue_action), maxLines = 1)
                }
            }
        }
    }
}
