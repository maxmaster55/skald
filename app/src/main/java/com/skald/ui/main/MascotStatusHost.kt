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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.skald.materialmascot.MaterialMascot
import com.skald.materialmascot.MascotExpression
import com.skald.presentation.mascot.MascotStatus
import com.skald.presentation.mascot.MascotStatusController
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.settings.general.components.currentMascotConfig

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
    val expression = if (!reactsToStatus) configured.expression else when (state.status) {
        MascotStatus.SUCCESS -> MascotExpression.SUCCESS
        MascotStatus.ERROR -> MascotExpression.ERROR
        MascotStatus.SLOW -> MascotExpression.SLEEPY
        MascotStatus.WORKING -> MascotExpression.FOCUSED
        MascotStatus.IDLE -> configured.expression
    }
    val description = when (state.status) {
        MascotStatus.IDLE -> R.string.mascot_status_idle
        MascotStatus.WORKING -> R.string.mascot_status_working
        MascotStatus.SLOW -> R.string.mascot_status_slow
        MascotStatus.SUCCESS -> R.string.mascot_status_success
        MascotStatus.ERROR -> R.string.mascot_status_error
    }
    val active = reactsToStatus && state.status != MascotStatus.IDLE
    val statusMotionBoost = when (state.status) {
        MascotStatus.ERROR, MascotStatus.SUCCESS -> 1.30f
        MascotStatus.WORKING -> 1.15f
        MascotStatus.SLOW, MascotStatus.IDLE -> 1f
    }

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
            MaterialMascot(
                modifier = Modifier.size(if (active) 64.dp else 42.dp),
                config = configured.copy(
                    enabled = true,
                    expression = expression,
                    motion = settings.mascotMotion.value,
                    motionScale = configured.motionScale * statusMotionBoost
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
