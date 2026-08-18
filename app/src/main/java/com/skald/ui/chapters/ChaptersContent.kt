/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.chapters

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.model.analysis.BookChapter
import com.skald.presentation.chapters.ChapterListItem
import com.skald.presentation.chapters.ChaptersEvent
import com.skald.presentation.chapters.ChaptersState
import com.skald.ui.common.components.common.AnalysisProgressCard
import com.skald.ui.common.components.common.SearchTextField
import com.skald.ui.common.components.common.StyledText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaptersContent(
    state: ChaptersState,
    onEvent: (ChaptersEvent) -> Unit,
    onOpenChapter: (BookChapter) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.go_back_content_desc)
                        )
                    }
                },
                title = {
                    SearchTextField(
                        modifier = Modifier.fillMaxWidth(),
                        initialQuery = state.query,
                        onQueryChange = { onEvent(ChaptersEvent.OnSearch(it)) },
                        onSearch = {}
                    )
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // Progress is shown inside the list rather than as a banner: it is
            // the explanation for a short or empty chapter list, so it belongs
            // where the user is already looking.
            // Keyed, like every other item in this list. Without keys the card
            // appearing or disappearing re-indexes all 500-odd chapter rows
            // beneath it, which is what made the list jump while analysis ran.
            val progress = state.progress
            if (state.progressLoaded && progress?.isFinished != true) {
                item(key = "analysis-progress") {
                    AnalysisProgressCard(
                        progress = progress,
                        modifier = Modifier.padding(16.dp),
                        onStart = { onEvent(ChaptersEvent.OnAnalyse) },
                        onRetry = { onEvent(ChaptersEvent.OnAnalyse) },
                        onResume = { onEvent(ChaptersEvent.OnResume) },
                        onCancel = { onEvent(ChaptersEvent.OnCancelAnalysis) }
                    )
                }
            }

            if (state.chapters.isEmpty() && !state.loading) {
                item(key = "chapters-empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        StyledText(
                            text = if (state.query.isBlank()) {
                                stringResource(R.string.chapters_empty)
                            } else {
                                stringResource(R.string.chapters_no_results, state.query)
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }

            items(state.chapters, key = { it.chapter.id }) { item ->
                ChapterRow(item = item, onClick = { onOpenChapter(item.chapter) })
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                )
            }
        }
    }
}

@Composable
private fun ChapterRow(item: ChapterListItem, onClick: () -> Unit) {
    val chapter = item.chapter

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StyledText(
                text = stringResource(R.string.chapter_numbered, chapter.index + 1),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.primary
                )
            )
            if (item.semanticMatch) {
                Spacer(Modifier.width(6.dp))
                // Marks a hit the user could not have reached by typing the
                // words — worth distinguishing from a literal match.
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.width(14.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        Spacer(Modifier.height(2.dp))
        StyledText(
            text = chapter.title.ifBlank { stringResource(R.string.chapters) },
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2
        )

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StyledText(
                text = stringResource(R.string.chapter_word_count, chapter.wordCount),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            if (item.readProgress > 0f) {
                StyledText(
                    text = stringResource(
                        R.string.chapter_read_percent,
                        (item.readProgress * 100).toInt()
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }

        if (item.readProgress > 0f) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { item.readProgress },
                modifier = Modifier.fillMaxWidth()
            )
        }

        item.matchSnippet?.let { snippet ->
            Spacer(Modifier.height(6.dp))
            StyledText(
                text = snippet,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 3
            )
        }
    }
}
