/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.start

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.maxmaster.materialmascot.live.BotStage
import com.skald.presentation.mascot.MascotMeaning
import com.skald.R
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.main.CompanionBot
import com.skald.ui.main.MascotSurroundings
import kotlinx.coroutines.delay

@Composable
fun StartSettingsScaffold(
    navigateForward: () -> Unit,
    content: @Composable () -> Unit
) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = {
            StartSettingsBottomBar(
                navigateForward = navigateForward
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(it)
                .padding(horizontal = 18.dp)
        ) {
            // Onboarding owns the stage: the floating pill stays away while
            // the companion greets you personally.
            DisposableEffect(Unit) {
                val stageClaim = BotStage.enter()
                onDispose { BotStage.exit(stageClaim) }
            }
            // The welcome is FROM the bot: it sits on a soft halo disc as the
            // hero of the header, lands waving (Happy), then settles into its
            // configured self and keeps living there.
            var greeting by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) {
                delay(1600)
                greeting = false
            }
            // Restyled on the appearance page: the bot grins for a beat.
            // Watched here rather than plumbed down from the dials — the
            // settings ARE the shared state, so the hero reacts to a change
            // made anywhere without the deck knowing this scaffold exists.
            val settings = LocalSettings.current
            val look = listOf(
                settings.mascotShape.value,
                settings.mascotEyeStyle.value,
                settings.mascotColor.value,
                settings.mascotFinish.value,
                settings.mascotCatEars.value.toString()
            )
            var cheering by remember { mutableStateOf(false) }
            var lookSeeded by remember { mutableStateOf(false) }
            LaunchedEffect(look) {
                // The first emission is just the stored look being read back,
                // not a change the user made — cheering at it would have the
                // bot celebrating the moment the page opens.
                if (!lookSeeded) {
                    lookSeeded = true
                    return@LaunchedEffect
                }
                cheering = true
                delay(900)
                cheering = false
            }
            // The fixed hero budget (halo + welcome copy + spacers) would
            // crowd out the settings list on compact screens, so scale the
            // hero down below ~600dp of height and keep the rhythm tight.
            val compactScreen = LocalConfiguration.current.screenHeightDp < 600
            val haloSize = if (compactScreen) 120.dp else 172.dp
            val botSize = if (compactScreen) 104.dp else 148.dp
            Spacer(modifier = Modifier.height(if (compactScreen) 12.dp else 18.dp))
            Box(
                modifier = Modifier.align(Alignment.CenterHorizontally),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(haloSize)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                )
                CompanionBot(
                    size = botSize,
                    surroundings = MascotSurroundings.Open,
                    state = when {
                        greeting -> MascotMeaning.Greeting.state
                        cheering -> MascotMeaning.Celebrating.state
                        else -> null
                    }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            StyledText(
                text = stringResource(
                    id = R.string.start_welcome,
                    stringResource(R.string.app_name)
                ),
                style = MaterialTheme.typography.headlineSmall.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                ),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(modifier = Modifier.height(4.dp))
            StyledText(
                text = stringResource(id = R.string.start_welcome_desc),
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                ),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(modifier = Modifier.height(12.dp))

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                content()
            }
        }
    }
}
