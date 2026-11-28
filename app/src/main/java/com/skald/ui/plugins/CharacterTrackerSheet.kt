/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.plugins

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.plugin.CharacterTrackerWidget
import com.skald.domain.plugin.TrackedCharacter
import com.skald.ui.common.components.common.StyledText

/**
 * Who's who, from the text read so far. Ranked by how often each person
 * appears, with a thin bar for the share — a list, not a chart.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterTrackerSheet(
    tracker: CharacterTrackerWidget,
    chapterTitle: String?,
    onDismiss: () -> Unit
) {
    var onlyThisChapter by rememberSaveable { mutableStateOf(false) }
    val ranked = remember(tracker) { tracker.characters.sortedByDescending { it.mentions } }
    val shown = if (onlyThisChapter) ranked.filter { it.inThisChapter } else ranked
    val most = ranked.firstOrNull()?.mentions?.coerceAtLeast(1) ?: 1

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            StyledText(
                text = stringResource(R.string.characters_title),
                style = MaterialTheme.typography.titleLarge
            )
            StyledText(
                text = if (chapterTitle != null) {
                    stringResource(R.string.characters_subtitle, ranked.size, chapterTitle)
                } else {
                    stringResource(R.string.characters_subtitle_no_chapter, ranked.size)
                },
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            Row(
                Modifier.padding(top = 12.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !onlyThisChapter,
                    onClick = { onlyThisChapter = false },
                    label = { StyledText(stringResource(R.string.characters_filter_all)) }
                )
                FilterChip(
                    selected = onlyThisChapter,
                    onClick = { onlyThisChapter = true },
                    label = { StyledText(stringResource(R.string.characters_filter_chapter)) }
                )
            }
        }
        if (shown.isEmpty()) {
            StyledText(
                text = stringResource(R.string.characters_empty_chapter),
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 24.dp)
            )
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(shown, key = { it.name }) { character ->
                CharacterRow(
                    character = character,
                    share = character.mentions / most.toFloat(),
                    modifier = Modifier.animateItem()
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun CharacterRow(character: TrackedCharacter, share: Float, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    StyledText(text = character.initials(), style = MaterialTheme.typography.titleSmall)
                }
            }
            // Present in the chapter on screen: a small dot on the avatar.
            if (character.inThisChapter) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(12.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape)
                        .padding(2.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StyledText(
                    text = character.name,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
                StyledText(
                    text = stringResource(R.string.characters_mentions, character.mentions),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFeatureSettings = "tnum"
                    )
                )
            }
            StyledText(
                text = character.note,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 2
            )
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(2.dp))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(share.coerceIn(0.02f, 1f))
                        .height(3.dp)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp))
                )
            }
            character.firstSeenChapter?.let {
                StyledText(
                    text = stringResource(R.string.characters_first_seen, it),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

private val HONORIFICS = setOf("Mr", "Mrs", "Miss", "Ms", "Dr", "Sir", "Lady", "Lord")

/** "Elizabeth Bennet" -> "EB", "Mr Darcy" -> "D": titles are not initials. */
private fun TrackedCharacter.initials(): String {
    val words = name.split(' ').filter { it.isNotBlank() && it.trimEnd('.') !in HONORIFICS }
    val letters = listOfNotNull(words.firstOrNull(), words.drop(1).lastOrNull()).map { it.first() }
    return letters.joinToString("").ifEmpty { name.take(1) }.uppercase()
}
