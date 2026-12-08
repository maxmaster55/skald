/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.live.DIZZY_FACE_THRESHOLD
import com.maxmaster.materialmascot.live.LocalMascotStatus
import com.maxmaster.materialmascot.live.LocalShakeDizzy
import com.maxmaster.materialmascot.live.dizzyWobble
import com.maxmaster.materialmascot.ui.MaterialBot
import com.skald.presentation.mascot.mascotExpression
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.settings.general.components.currentMascotConfig

/**
 * Skald's one mascot composable. It resolves what the bot shows — a shake's
 * dizzy spell, then the screen's [state], then the app-wide status bus, then
 * the configured rest state — and [MascotSurroundings] decides whether that
 * state may paint outside the body.
 */
@Composable
fun CompanionBot(
    size: Dp,
    surroundings: MascotSurroundings,
    modifier: Modifier = Modifier,
    state: BotState? = null,
    color: Color? = null,
    eyeColor: Color? = null,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null
) {
    val settings = LocalSettings.current
    // MaterialBot forces enabled=true internally, so the kill switch has to win here.
    if (!settings.mascotEnabled.value) return
    val configured = currentMascotConfig(size)
    val bus = LocalMascotStatus.current?.state?.collectAsState()?.value
    val dizzy = LocalShakeDizzy.current
    val requested = when {
        dizzy != null && dizzy.level.floatValue > DIZZY_FACE_THRESHOLD -> BotState.Dizzy
        state != null -> state
        settings.mascotReactToStatus.value && bus != null ->
            mascotExpression(bus.status) ?: configured.state
        else -> configured.state
    }

    MaterialBot(
        config = configured.copy(
            enabled = true,
            state = requested,
            color = color ?: configured.color,
            eyeColor = eyeColor ?: configured.eyeColor
        ).inSlot(surroundings),
        modifier = modifier
            .dizzyWobble(dizzy, enabled = configured.motion)
            .mascotSlot(size, surroundings),
        contentDescription = contentDescription,
        onClick = onClick
    )
}
