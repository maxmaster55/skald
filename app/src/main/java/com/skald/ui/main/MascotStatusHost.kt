/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.main

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.ui.MaterialBot
import com.skald.presentation.mascot.MascotStatus
import com.skald.presentation.mascot.MascotStatusController
import com.skald.presentation.mascot.LocalShakeDizzy
import com.skald.presentation.mascot.dizzyWobble
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.settings.general.components.currentMascotConfig
import kotlinx.coroutines.delay

/** Above this dizziness the bot's face gives up and goes Silly. */
private const val DIZZY_FACE_THRESHOLD = 0.25f

/**
 * Keeps the companion visible throughout the app and turns real background
 * operations into an eye-only status language. The compact idle state stays
 * out of the way; active states expand briefly so their meaning is obvious.
 */
@Composable
fun MascotStatusHost(
    controller: MascotStatusController,
    modifier: Modifier = Modifier
) {
    val state = controller.state.collectAsStateWithLifecycle().value
    val settings = LocalSettings.current
    if (!settings.mascotEnabled.value) return

    val configured = currentMascotConfig()
    val reactsToStatus = settings.mascotReactToStatus.value
    val botState = if (!reactsToStatus) configured.state else when (state.status) {
        MascotStatus.SUCCESS -> BotState.Happy
        MascotStatus.ERROR -> BotState.Alert
        MascotStatus.SLOW -> BotState.Sleepy
        MascotStatus.WORKING -> BotState.Working
        MascotStatus.IDLE -> configured.state
    }

    // App awareness: greet a theme flip with a wink once the new coat lands.
    val surfaceLuminance = MaterialTheme.colorScheme.surface.luminance()
    var celebrating by remember { mutableStateOf(false) }
    var firstComposition by remember { mutableStateOf(true) }
    LaunchedEffect(surfaceLuminance) {
        if (firstComposition) {
            firstComposition = false
            return@LaunchedEffect
        }
        celebrating = true
        delay(1600)
        celebrating = false
    }
    val awareState = if (celebrating && state.status == MascotStatus.IDLE) {
        BotState.Happy
    } else {
        botState
    }
    // Shaken too hard: the wobble takes over the face until it sobers up.
    // Reading the level here subscribes the host for the dizzy spell only —
    // the decay ticks a couple of seconds, then this stops recomposing.
    val dizzy = LocalShakeDizzy.current
    val shownState =
        if (dizzy != null && dizzy.level.floatValue > DIZZY_FACE_THRESHOLD) BotState.Silly
        else awareState
    val description = when (state.status) {
        MascotStatus.IDLE -> R.string.mascot_status_idle
        MascotStatus.WORKING -> R.string.mascot_status_working
        MascotStatus.SLOW -> R.string.mascot_status_slow
        MascotStatus.SUCCESS -> R.string.mascot_status_success
        MascotStatus.ERROR -> R.string.mascot_status_error
    }
    val active = reactsToStatus && state.status != MascotStatus.IDLE

    Surface(
        modifier = modifier
            .animateContentSize()
            .then(if (active) Modifier else Modifier.size(48.dp)),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f),
        tonalElevation = 3.dp,
        shadowElevation = if (active) 5.dp else 2.dp
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (active) 10.dp else 3.dp,
                vertical = 3.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MaterialBot(
                modifier = Modifier.dizzyWobble(
                    dizzy,
                    enabled = settings.mascotMotion.value
                ),
                config = configured.copy(
                    enabled = true,
                    state = shownState,
                    // Constant size: the pill expands for the label only, so
                    // the companion never jumps between sizes.
                    size = 42.dp
                ),
                contentDescription = stringResource(description)
            )
            if (active) {
                Text(
                    text = stringResource(description),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}
