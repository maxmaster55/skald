/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.animation.animateContentSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.maxmaster.materialmascot.live.BotStage
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.maxmaster.materialmascot.engine.BotState
import com.skald.R
import com.skald.domain.plugin.ReadingStatsWidget
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.main.CompanionBot
import com.skald.ui.theme.SkaldBookFont

/**
 * "Previously on…" as a card over the page, for the recap the reader opens by
 * itself when someone comes back to a book. The page stays in view under it,
 * and the bot hands it over, in the same voice as the library's resume card.
 */
@Composable
fun RecapCard(
    chapterTitle: String?,
    daysAway: Int?,
    loading: Boolean,
    summary: String,
    lastLines: String,
    onDismiss: () -> Unit,
    onCharacters: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    // One bot per screen: while the card's bot speaks, the floating one steps aside.
    DisposableEffect(Unit) {
        val claim = BotStage.enter()
        onDispose { BotStage.exit(claim) }
    }
    val muted = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.72f)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        tonalElevation = 2.dp,
        shadowElevation = 6.dp
    ) {
        Column(
            Modifier
                // The summary arrives after the card: grow to fit it in place.
                .animateContentSize()
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CompanionBot(size = 32.dp, state = if (loading) BotState.Thinking else BotState.Reading)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = stringResource(R.string.recap_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    val meta = listOfNotNull(
                        chapterTitle?.takeIf { it.isNotBlank() },
                        daysAway?.let {
                            if (it == 1) stringResource(R.string.recap_day_away)
                            else stringResource(R.string.recap_days_away, it)
                        }
                    )
                    if (meta.isNotEmpty()) {
                        StyledText(
                            text = meta.joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium.copy(color = muted),
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            when {
                loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(Modifier.width(10.dp))
                    StyledText(
                        text = stringResource(R.string.recap_writing),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                summary.isNotEmpty() -> StyledText(text = summary, style = MaterialTheme.typography.bodyMedium)
                lastLines.isNotEmpty() -> StyledText(
                    text = stringResource(R.string.recap_no_model),
                    style = MaterialTheme.typography.bodySmall.copy(color = muted)
                )
                else -> StyledText(
                    text = stringResource(R.string.recap_nothing_yet),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (!loading && lastLines.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                LastLines(lastLines, muted)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.End
            ) {
                if (onCharacters != null) {
                    TextButton(onClick = onCharacters) {
                        StyledText(stringResource(R.string.recap_whos_who))
                    }
                }
                TextButton(onClick = onDismiss) {
                    StyledText(stringResource(R.string.recap_continue))
                }
            }
        }
    }
}

/** The verbatim last lines, in the book's own voice, so a paraphrase can be checked. */
@Composable
private fun LastLines(text: String, labelColor: androidx.compose.ui.graphics.Color) {
    Row(Modifier.height(IntrinsicSize.Min)) {
        Box(
            Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(
                    MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.24f),
                    RoundedCornerShape(1.dp)
                )
        )
        Spacer(Modifier.width(12.dp))
        Column {
            StyledText(
                text = stringResource(R.string.recap_left_off),
                style = MaterialTheme.typography.labelSmall.copy(color = labelColor)
            )
            StyledText(
                text = text,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = SkaldBookFont),
                maxLines = 4
            )
        }
    }
}

/**
 * The reading-stats widget on the library: three figures, each one a number
 * with what it counts. No chart — a week is three facts, not a trend.
 */
@Composable
fun ReadingStatsCard(stats: ReadingStatsWidget, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            StyledText(
                text = stringResource(R.string.stats_title),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                StatFigure(
                    value = formatMinutes(stats.minutesThisWeek),
                    label = stringResource(R.string.stats_read),
                    change = weekChange(stats.minutesThisWeek - stats.minutesLastWeek),
                    modifier = Modifier.weight(1.4f)
                )
                StatFigure(
                    value = stats.streakDays.toString(),
                    label = stringResource(R.string.stats_streak),
                    modifier = Modifier.weight(1f)
                )
                StatFigure(
                    value = stats.pagesThisWeek.toString(),
                    label = stringResource(R.string.stats_pages),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun StatFigure(value: String, label: String, modifier: Modifier = Modifier, change: String? = null) {
    Column(modifier) {
        StyledText(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontFeatureSettings = "tnum",
                color = MaterialTheme.colorScheme.onSurface
            ),
            maxLines = 1
        )
        StyledText(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            maxLines = 1
        )
        if (change != null) {
            StyledText(
                text = change,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Start
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun formatMinutes(minutes: Int): String =
    if (minutes >= 60) {
        stringResource(R.string.stats_hours_minutes, minutes / 60, minutes % 60)
    } else {
        stringResource(R.string.stats_minutes, minutes)
    }

@Composable
private fun weekChange(deltaMinutes: Int): String = when {
    deltaMinutes > 0 -> stringResource(R.string.stats_vs_last_week_more, formatMinutes(deltaMinutes))
    deltaMinutes < 0 -> stringResource(R.string.stats_vs_last_week_less, formatMinutes(-deltaMinutes))
    else -> stringResource(R.string.stats_vs_last_week_same)
}
