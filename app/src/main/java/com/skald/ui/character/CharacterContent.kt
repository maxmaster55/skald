/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.character

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.skald.R
import com.skald.data.images.ImageCandidate
import com.skald.presentation.character.CharacterPhase
import com.skald.presentation.character.CharacterState
import com.skald.presentation.character.ImageSearch
import com.skald.ui.common.components.pill.PillSize
import com.skald.ui.common.components.pill.PillTone
import com.skald.ui.common.components.pill.SkaldPill
import com.skald.ui.common.components.skeleton.Skeleton
import com.skald.ui.common.components.state.StateBlock
import com.skald.ui.states.CharacterLoading
import com.skald.ui.common.components.common.StyledText

/**
 * One character: picture, who they are, and which voice reads them.
 *
 * The picture is optional by design — most characters in most books will never
 * have one, so the placeholder is a first-class state rather than an error, and
 * the page reads the same with or without it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterContent(
    state: CharacterState,
    onFindAlternatives: () -> Unit,
    onChoose: (ImageCandidate) -> Unit,
    onRemoveImage: () -> Unit,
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
                title = {}
            )
        }
    ) { padding ->
        when (state.phase) {
            CharacterPhase.Loading -> {
                CharacterLoading(Modifier.padding(padding))
                return@Scaffold
            }
            CharacterPhase.Missing -> {
                StateBlock(
                    title = stringResource(R.string.character_missing_title),
                    body = stringResource(R.string.character_missing_body),
                    modifier = Modifier.padding(padding).padding(20.dp),
                    actions = { SkaldPill(stringResource(R.string.go_back_content_desc), onBack, size = PillSize.Compact) }
                )
                return@Scaffold
            }
            CharacterPhase.Content -> Unit
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Portrait(state)

            Spacer(Modifier.height(20.dp))
            StyledText(text = state.name, style = MaterialTheme.typography.headlineSmall)

            Spacer(Modifier.height(4.dp))
            StyledText(
                text = state.book.title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 2
            )

            state.voiceName?.let { voice ->
                Spacer(Modifier.height(10.dp))
                StyledText(
                    text = stringResource(R.string.character_voice, voice),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.primary
                    )
                )
            }

            Spacer(Modifier.height(12.dp))
            StatChips(state)

            state.sourceName?.takeIf { state.imageUrl != null }?.let { source ->
                Spacer(Modifier.height(6.dp))
                StyledText(
                    text = stringResource(R.string.character_image_source, source),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkaldPill(
                    stringResource(
                        if (state.imageUrl == null) R.string.character_find_image
                        else R.string.character_replace_image
                    ),
                    onFindAlternatives,
                    tone = PillTone.Tonal,
                    size = PillSize.Compact
                )
                if (state.imageUrl != null) {
                    SkaldPill(
                        stringResource(R.string.character_remove_image),
                        onRemoveImage,
                        tone = PillTone.Outline,
                        size = PillSize.Compact
                    )
                }
            }

            when (val search = state.imageSearch) {
                ImageSearch.Idle -> Unit
                ImageSearch.Searching -> {
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        repeat(3) { Skeleton(MaterialTheme.shapes.medium, Modifier.size(96.dp, 128.dp)) }
                    }
                }
                ImageSearch.NothingFound -> {
                    Spacer(Modifier.height(12.dp))
                    StyledText(
                        text = stringResource(R.string.character_no_images),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
                is ImageSearch.Found -> {
                    Spacer(Modifier.height(12.dp))
                    StyledText(
                        text = stringResource(R.string.character_pick_image),
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(search.candidates, key = { it.imageUrl }) { candidate ->
                            Surface(
                                modifier = Modifier
                                    .size(96.dp, 128.dp)
                                    .clickable { onChoose(candidate) },
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                AsyncImage(
                                    model = candidate.thumbnailUrl ?: candidate.imageUrl,
                                    contentDescription = candidate.title,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun Portrait(state: CharacterState) {
    Surface(
        modifier = Modifier
            .fillMaxWidth(0.62f)
            .aspectRatio(3f / 4f),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp
    ) {
        if (state.imageUrl != null) {
            AsyncImage(
                model = state.imageUrl,
                contentDescription = state.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            // Not an error state: most characters will never have a picture, and
            // an initial reads better than a broken-image glyph.
            Box(contentAlignment = Alignment.Center) {
                if (state.name.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .size(88.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        StyledText(
                            text = state.name.take(1).uppercase(),
                            style = MaterialTheme.typography.displaySmall.copy(
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        )
                    }
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Person,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatChips(state: CharacterState) {
    // These read as four separate facts, so they are shown as four things. Run
    // together on one line, separated by interpuncts, they scanned as a single
    // grey sentence that the eye skipped.
    val stats = buildList {
        add(stringResource(R.string.novel_search_character_mentions, state.mentionCount))
        state.gender?.takeIf { !it.equals("UNKNOWN", ignoreCase = true) }?.let { add(it.lowercase()) }
        if (state.firstChapterIndex >= 0) {
            add(stringResource(R.string.novel_search_character_first_chapter, state.firstChapterIndex + 1))
        }
        state.importance.takeIf { it != "UNKNOWN" }?.let { add(it.lowercase()) }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        stats.forEach { stat ->
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                StyledText(
                    text = stat,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }
    }
}
