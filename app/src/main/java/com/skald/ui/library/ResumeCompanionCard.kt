/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.maxmaster.materialmascot.live.BotStage
import com.skald.presentation.mascot.MascotMeaning
import com.skald.ui.main.CompanionBot
import com.skald.ui.main.MascotSurroundings
import com.skald.R
import com.skald.domain.model.history.History
import com.skald.ui.common.components.common.StyledText

/**
 * The resume companion: the bot remembers where you stopped and hands the
 * book back. One tap on the card (or the bot) opens the reader at position.
 */
@Composable
fun ResumeCompanionCard(
    history: History,
    navigateToReader: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    DisposableEffect(Unit) {
        val stageClaim = BotStage.enter()
        onDispose { BotStage.exit(stageClaim) }
    }

    val book = history.book
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clickable { navigateToReader(book.id) },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp
    ) {
        // Lives inside the library's scrolling container now (leading grid
        // item), so swipes already propagate through the list's own scroll
        // connection — a nested verticalScroll here would crash under the
        // infinite max-height constraints lazy containers measure with.
        Box {
            Row(
                // Generous vertical padding: the live bot's head bobs past its
                // layout box, and tighter insets clipped it flat against the
                // card edge — it read as "trapped".
                Modifier.padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // The bot becomes a play button: this card is "carry on with
                // your book".
                CompanionBot(
                    size = 34.dp,
                    surroundings = MascotSurroundings.BesideText,
                    state = MascotMeaning.Playing.state
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    StyledText(
                        text = stringResource(R.string.resume_companion_title),
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    )
                    Spacer(Modifier.height(2.dp))
                    StyledText(
                        text = book.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        maxLines = 1
                    )
                    if (book.progress > 0f) {
                        StyledText(
                            text = "${(book.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                            )
                        )
                    }
                }
            }
        }
    }
}
