/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.novel_search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.skald.R
import com.skald.domain.model.analysis.AnalysisStatus
import com.skald.domain.model.analysis.NovelEntity
import com.skald.domain.model.analysis.SearchFilter
import com.skald.domain.model.analysis.SearchResult
import com.skald.domain.model.analysis.SearchResultType
import com.skald.presentation.novel_search.NovelSearchEvent
import com.skald.presentation.novel_search.NovelSearchState
import com.skald.ui.common.components.common.AnalysisProgressCard
import com.skald.ui.common.components.common.SearchTextField
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.components.placeholder.EmptyPlaceholder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovelSearchContent(
    state: NovelSearchState,
    /**
     * What the field starts with. Separate from `state.query` because the field
     * remembers its own text and must not be reset on every keystroke — only the
     * value the screen was opened with belongs here.
     */
    initialQuery: String,
    onEvent: (NovelSearchEvent) -> Unit,
    onOpenResult: (SearchResult) -> Unit,
    onOpenCharacter: (NovelEntity) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            Column {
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
                            initialQuery = initialQuery,
                            onQueryChange = { onEvent(NovelSearchEvent.OnQueryChange(it)) },
                            onSearch = {}
                        )
                    },
                    actions = {
                        if (state.query.isNotBlank()) {
                            TextButton(onClick = { onEvent(NovelSearchEvent.OnAsk) }) {
                                StyledText(text = stringResource(R.string.novel_search_ask))
                            }
                        }
                    }
                )

                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SearchFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = state.filter == filter,
                            onClick = { onEvent(NovelSearchEvent.OnFilterChange(filter)) },
                            label = { StyledText(text = stringResource(filter.label())) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            val progress = state.progress
            // No resume/cancel buttons on this screen — the card is only a live
            // progress readout, so a stopped book (which would offer a dead
            // Resume) is hidden rather than shown.
            if (progress != null && !progress.isFinished &&
                progress.status != AnalysisStatus.CANCELLED
            ) {
                item(key = "analysis-progress") {
                    AnalysisProgressCard(
                        progress = progress,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            // Search already works without the encoder; this offers the upgrade
            // rather than blocking on it, which is why it sits below the results
            // and not in front of them.
            if (!state.semanticModelInstalled) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        )
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            StyledText(
                                text = stringResource(R.string.novel_search_semantic_model),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(Modifier.height(4.dp))
                            StyledText(
                                text = stringResource(R.string.novel_search_semantic_model_desc),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                            TextButton(
                                onClick = { onEvent(NovelSearchEvent.OnDownloadSemanticModel) }
                            ) {
                                StyledText(
                                    text = stringResource(R.string.novel_search_download_model)
                                )
                            }
                        }
                    }
                }
            }

            if (state.answering) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp))
                        StyledText(text = stringResource(R.string.novel_search_thinking))
                    }
                }
            }

            state.answer?.let { answer ->
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            StyledText(
                                text = stringResource(R.string.novel_search_answer),
                                style = MaterialTheme.typography.labelMedium
                            )
                            Spacer(Modifier.height(6.dp))
                            StyledText(
                                text = answer.answer,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (answer.sources.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                StyledText(
                                    text = stringResource(R.string.novel_search_sources),
                                    style = MaterialTheme.typography.labelMedium
                                )
                                answer.sources.forEach { source ->
                                    TextButton(onClick = { onOpenResult(source) }) {
                                        StyledText(
                                            text = source.title,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.query.isBlank()) {
                if (state.characters.isEmpty()) {
                    item(key = "hint") { Hint(stringResource(R.string.novel_search_empty)) }
                } else {
                    item(key = "cast-header") {
                        StyledText(
                            text = stringResource(R.string.novel_search_cast),
                            modifier = Modifier.padding(
                                start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp
                            ),
                            style = MaterialTheme.typography.titleSmall.copy(
                                color = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                    items(state.characters, key = { it.id }) { character ->
                        CharacterRow(
                            character = character,
                            onClick = { onOpenCharacter(character) }
                        )
                    }
                }
            } else if (state.results.isEmpty() && !state.searching) {
                item(key = "no-results") {
                    EmptyPlaceholder(
                        // fillParentMaxSize, not a bare call: EmptyPlaceholder
                        // scrolls internally, and a lazy item measures its child
                        // with an unbounded height — which Compose rejects at
                        // draw time with "Vertically scrollable component was
                        // measured with an infinity maximum height constraints".
                        modifier = Modifier.fillParentMaxSize(),
                        message = stringResource(R.string.novel_search_no_results, state.query),
                        icon = rememberVectorPainter(Icons.Outlined.SearchOff)
                    )
                }
            }

            items(
                state.results,
                key = { "${it.type}-${it.readerIndex}-${it.startOffset}" }
            ) { result ->
                ResultRow(result = result, onClick = { onOpenResult(result) })
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                )
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        StyledText(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }
}

@Composable
private fun ResultRow(result: SearchResult, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = result.type.icon(),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            StyledText(
                text = stringResource(result.type.label()),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = MaterialTheme.colorScheme.primary
                )
            )
            if (result.semantic) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        StyledText(
            text = result.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2
        )

        if (result.snippet.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            StyledText(
                text = result.snippet,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 4
            )
        }

        if (result.characters.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            StyledText(
                text = result.characters.joinToString(", "),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 1
            )
        }
    }
}

private fun SearchFilter.label(): Int = when (this) {
    SearchFilter.ALL -> R.string.novel_search_filter_all
    SearchFilter.CHAPTERS -> R.string.novel_search_filter_chapters
    SearchFilter.PASSAGES -> R.string.novel_search_filter_passages
    SearchFilter.CHARACTERS -> R.string.novel_search_filter_characters
    SearchFilter.EVENTS -> R.string.novel_search_filter_events
    SearchFilter.QUOTES -> R.string.novel_search_filter_quotes
    SearchFilter.LOCATIONS -> R.string.novel_search_filter_locations
}

private fun SearchResultType.label(): Int = when (this) {
    SearchResultType.CHAPTER -> R.string.novel_search_filter_chapters
    SearchResultType.PASSAGE -> R.string.novel_search_filter_passages
    SearchResultType.CHARACTER -> R.string.novel_search_filter_characters
    SearchResultType.EVENT -> R.string.novel_search_filter_events
    SearchResultType.QUOTE -> R.string.novel_search_filter_quotes
    SearchResultType.LOCATION -> R.string.novel_search_filter_locations
}

private fun SearchResultType.icon(): ImageVector = when (this) {
    SearchResultType.CHAPTER, SearchResultType.PASSAGE ->
        Icons.AutoMirrored.Outlined.MenuBook
    SearchResultType.CHARACTER -> Icons.Outlined.Person
    SearchResultType.EVENT -> Icons.Outlined.Timeline
    SearchResultType.QUOTE -> Icons.Outlined.FormatQuote
    SearchResultType.LOCATION -> Icons.Outlined.Place
}

/**
 * A cast entry: initial, name, and how present they are in the book.
 *
 * The circle is a deliberate placeholder shape rather than a blank — it is the
 * same slot a discovered portrait drops into, so the list does not re-flow when
 * images arrive.
 */
@Composable
private fun CharacterRow(character: NovelEntity, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            // The initial is drawn first so a thumbnail that fails to load (or
            // that is still arriving) leaves a letter, not an empty circle.
            StyledText(
                text = character.name.take(1).uppercase(),
                style = MaterialTheme.typography.titleMedium.copy(
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            )
            val thumbnail = character.image.thumbnailUrl ?: character.image.imageUrl
            if (thumbnail != null) {
                AsyncImage(
                    model = thumbnail,
                    contentDescription = character.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
        }

        Column(Modifier.weight(1f)) {
            StyledText(
                text = character.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1
            )
            StyledText(
                text = buildList {
                    add(
                        stringResource(
                            R.string.novel_search_character_mentions,
                            character.mentionCount
                        )
                    )
                    character.gender
                        ?.takeIf { !it.equals("UNKNOWN", ignoreCase = true) }
                        ?.let { add(it.lowercase()) }
                    if (character.firstChapterIndex >= 0) {
                        add(
                            stringResource(
                                R.string.novel_search_character_first_chapter,
                                character.firstChapterIndex + 1
                            )
                        )
                    }
                }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 1
            )
        }
    }
}
