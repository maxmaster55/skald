/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.live.LiveBot
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.settings.general.components.currentMascotConfig

/**
 * Skald's face of the mascot library's [LiveBot]: the single composable every
 * screen renders, so exactly one place decides what the bot feels.
 *
 * Library [LiveBot] already owns the universal reactions — shake-dizzy face
 * and wobble for every instance, and the app-wide status bus mood (analysis,
 * chat, downloads...) when no explicit state is given. This wrapper only
 * adds Skald's own settings: themed colors, size, and whether the user
 * opted into status reactions at all.
 */
@Composable
fun CompanionBot(
    size: Dp,
    modifier: Modifier = Modifier,
    state: BotState? = null,
    color: Color? = null,
    eyeColor: Color? = null,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null
) {
    val settings = LocalSettings.current
    // The kill switch wins everywhere: LiveBot/MaterialBot force enabled=true
    // internally, so without this early-out the preview, refresh indicator and
    // splash bots stayed on screen with the mascot disabled.
    if (!settings.mascotEnabled.value) return
    val configured = currentMascotConfig(size)

    // Status reactions opted out: pin the configured state so the bus cannot
    // reach the bot; otherwise pass the override through (null = let the
    // library's bus drive).
    val reactsToStatus = settings.mascotReactToStatus.value
    val effectiveState = state ?: if (reactsToStatus) null else configured.state

    LiveBot(
        config = configured.copy(
            enabled = true,
            color = color ?: configured.color,
            eyeColor = eyeColor ?: configured.eyeColor
        ).inSlot(),
        modifier = modifier.mascotSlot(size),
        state = effectiveState,
        contentDescription = contentDescription,
        onClick = onClick
    )
}
