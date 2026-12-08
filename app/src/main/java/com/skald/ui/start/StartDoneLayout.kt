/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.start

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.skald.presentation.mascot.MascotMeaning
import com.skald.R
import com.maxmaster.materialmascot.live.BotStage
import com.skald.data.source.PinnedSources
import com.skald.data.source.SourceCatalog
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.online.SourcePickerSheet
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.main.CompanionBot
import com.skald.ui.main.MascotSurroundings

@Composable
fun StartDoneLayout(
    paddingValues: PaddingValues,
    greet: () -> Unit
) {
    // Landing here IS the finish line: the whole app plays the excited
    // greeting arc while this screen is on stage.
    LaunchedEffect(Unit) {
        greet()
    }
    // Centered via a Box instead of Arrangement.Center: inside a scrollable
    // Column, centering offsets the content negatively and the top (the bot's
    // head) becomes unreachable on small screens or in landscape.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(paddingValues),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // The companion owns this moment: a full live bot on a soft halo,
            // visibly happy the setup worked, reacting to shakes and app-wide
            // work like it does everywhere else.
            DisposableEffect(Unit) {
                val stageClaim = BotStage.enter()
                onDispose { BotStage.exit(stageClaim) }
            }
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(300.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                )
                CompanionBot(size = 240.dp, surroundings = MascotSurroundings.Open, state = MascotMeaning.Celebrating.state)
            }
            Spacer(modifier = Modifier.height(16.dp))
            StyledText(
                text = stringResource(id = R.string.start_done),
                style = MaterialTheme.typography.headlineMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
            )
            Spacer(modifier = Modifier.height(4.dp))
            StyledText(
                text = stringResource(id = R.string.start_done_desc),
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            )
            Spacer(modifier = Modifier.height(24.dp))
            // Asked here rather than buried in Settings: this is the first
            // screen where the companion is the whole subject, so "where
            // should it live?" lands while the reader is already looking at it.
            StartMascotPlacementCard()
            Spacer(modifier = Modifier.height(12.dp))
            StartOnlineOptionCard()
            Spacer(modifier = Modifier.height(12.dp))
            StartSourceSelectorCard()
        }
    }
}

/**
 * Lets the reader pick which catalog the online screen opens with, straight
 * from the setup finish line. Same visual language as the option card above:
 * a quiet card, showing the current catalog and opening the picker sheet.
 */
@Composable
private fun StartSourceSelectorCard() {
    val settings = LocalSettings.current
    val selected = settings.onlineSource.value
    var showPicker by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.TravelExplore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                StyledText(
                    text = stringResource(R.string.start_source_card_title),
                    style = MaterialTheme.typography.titleSmall
                )
                StyledText(
                    text = stringResource(R.string.start_source_card_desc),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
                TextButton(onClick = { showPicker = true }) {
                    StyledText(
                        text = (SourceCatalog.byId[selected]
                            ?: SourceCatalog.all.firstOrNull())?.name
                            ?: stringResource(R.string.source_picker_title)
                    )
                }
            }
        }
    }

    val pinnedSources = PinnedSources.decode(settings.pinnedSources.value)
    if (showPicker) {
        SourcePickerSheet(
            selectedId = selected,
            onSelect = { settings.onlineSource.update(it) },
            onDismiss = { showPicker = false },
            pinned = pinnedSources,
            onPinToggle = { id ->
                settings.pinnedSources.update(
                    PinnedSources.encode(PinnedSources.toggle(pinnedSources, id))
                )
            }
        )
    }
}
