/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.book_info

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.skald.core.helpers.calculateProgress
import com.skald.domain.model.library.Book
import com.skald.presentation.audiobook.AudiobookModel
import com.skald.presentation.book_info.BookInfoEvent
import com.skald.ui.common.components.common.StyledText

/**
 * The hero actions on the novel screen, right under the cover: Listen and Read.
 *
 * Listen is the primary action for an audiobook-first reader. When an audiobook
 * is ready it toggles playback; when there is none yet it starts the same
 * estimate flow the audiobook card offers, so the two surfaces never disagree
 * about state — they share one [AudiobookModel].
 */
@Composable
fun BookInfoLayoutHeroActions(
    book: Book,
    navigateToReader: (BookInfoEvent.OnNavigateToReader) -> Unit
) {
    val audiobookModel = hiltViewModel<AudiobookModel>()
    val progress by audiobookModel.progress.collectAsStateWithLifecycle()
    val loaded by audiobookModel.loaded.collectAsStateWithLifecycle()
    val playback by audiobookModel.playback.collectAsStateWithLifecycle()

    LaunchedEffect(book.id) { audiobookModel.init(book.id) }

    // Chapters render in book order, so the first COMPLETE chapter is already
    // safe to listen to — the rest keep rendering in the background service
    // while it plays, instead of making the reader wait for the whole book.
    val ready = progress?.hasPlayableAudio == true
    val playing = ready &&
        playback.isActive && playback.bookId == book.id && playback.isPlaying

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Listen only earns a hero slot once there is audio to listen to. Before
        // the audiobook exists the sole action is Read; starting the conversion
        // belongs to the audiobook card below, not the hero.
        if (ready) {
            HeroAction(
                modifier = Modifier.weight(1f),
                icon = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                label = if (playing) stringResource(R.string.audiobook_pause)
                else stringResource(R.string.listen),
                enabled = loaded,
                onClick = {
                    when {
                        ready -> audiobookModel.playOrToggle()
                        progress == null -> audiobookModel.measure()
                        else -> audiobookModel.resume()
                    }
                }
            )
        }

        HeroAction(
            modifier = Modifier.weight(1f),
            icon = Icons.AutoMirrored.Filled.MenuBook,
            label = if (book.progress == 0f) stringResource(R.string.start_reading)
            else stringResource(
                id = R.string.continue_reading_query,
                "${book.progress.calculateProgress(1)}%"
            ),
            onClick = {
                navigateToReader(BookInfoEvent.OnNavigateToReader)
            }
        )
    }
}

/** A rounded hero tile: icon above the label, mirroring the action tiles below. */
@Composable
private fun HeroAction(
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    val background = if (enabled) MaterialTheme.colorScheme.primaryContainer
    else MaterialTheme.colorScheme.surfaceContainerLow
    val content = if (enabled) MaterialTheme.colorScheme.onPrimaryContainer
    else MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(background)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 16.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(24.dp)
        )
        StyledText(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                color = content,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            ),
            maxLines = 2
        )
    }
}