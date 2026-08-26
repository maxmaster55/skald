/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.start

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.helpers.LocalSettings

/** The two places the companion can live. Stored as the raw setting string. */
private const val FLOATING = "FLOATING"
private const val NAV_BAR = "NAV_BAR"

/**
 * Where the companion should live, asked once at the finish line.
 *
 * A picture rather than a pair of words: both options are places on a screen,
 * and a labelled dot on a phone outline answers "where will it be?" in one
 * look, which two chips reading "Floating"/"Navigation bar" never do.
 */
@Composable
fun StartMascotPlacementCard() {
    val settings = LocalSettings.current
    val placement = settings.mascotPlacement.value

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            StyledText(
                text = stringResource(R.string.mascot_placement_option),
                style = MaterialTheme.typography.titleSmall
            )
            StyledText(
                text = stringResource(R.string.mascot_placement_desc),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PlacementChoice(
                    modifier = Modifier.weight(1f),
                    label = stringResource(R.string.mascot_placement_floating),
                    selected = placement != NAV_BAR,
                    onClick = { settings.mascotPlacement.update(FLOATING) },
                    preview = { PhonePreview(navBarBot = false) }
                )
                PlacementChoice(
                    modifier = Modifier.weight(1f),
                    label = stringResource(R.string.mascot_placement_nav_bar),
                    selected = placement == NAV_BAR,
                    onClick = { settings.mascotPlacement.update(NAV_BAR) },
                    preview = { PhonePreview(navBarBot = true) }
                )
            }
        }
    }
}

@Composable
private fun PlacementChoice(
    modifier: Modifier = Modifier,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    preview: @Composable () -> Unit
) {
    // The border is the whole selection signal, so it animates rather than
    // snapping — the same easing the rest of the setup flow moves with.
    val border by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant,
        label = "placementBorder"
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = border,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        preview()
        Spacer(Modifier.height(8.dp))
        StyledText(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            ),
            maxLines = 1
        )
    }
}

/**
 * A phone-shaped thumbnail with a dot where the bot would sit: loose in the
 * bottom-right corner, or centered inside the navigation bar strip.
 */
@Composable
private fun PhonePreview(navBarBot: Boolean) {
    val dot = MaterialTheme.colorScheme.primary
    val strip = MaterialTheme.colorScheme.surfaceContainerHighest

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.62f)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface)
    ) {
        // The nav bar strip along the bottom, present either way — it is what
        // the centered option sits inside and the floating option sits above.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .align(Alignment.BottomCenter)
                .background(strip),
            contentAlignment = Alignment.Center
        ) {
            if (navBarBot) {
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(dot)
                )
            }
        }
        if (!navBarBot) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 6.dp, bottom = 20.dp)
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(dot)
            )
        }
    }
}
