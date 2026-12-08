/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.splash

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.maxmaster.materialmascot.engine.BotState
import com.skald.ui.main.CompanionBot
import com.skald.ui.main.MascotSurroundings
import kotlinx.coroutines.delay

private val SplashInk = Color(0xFF0A0A0C)

/**
 * The launch moment: the companion winks at you before the app appears.
 *
 * Continues the system splash's ink field so there is no color jump, and the
 * bot itself is the live renderer — same engine, real wink morph. Keep it on
 * screen until settings finish initializing AND a short minimum beat passes,
 * then it fades into the app.
 *
 * The field stays ink for brand consistency in either theme (the companion
 * itself keeps its themed colors from the app palette).
 */
@Composable
fun BotSplashOverlay(
    visible: Boolean
) {
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.fillMaxSize(),
        exit = fadeOut(tween(380))
    ) {
        var winking by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(1500)
                winking = true
                delay(650)
                winking = false
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(SplashInk),
            contentAlignment = Alignment.Center
        ) {
            // YOUR bot welcomes you: themed colors, chosen eye style and
            // shape all ride the shared CompanionBot. The wink loop is an
            // explicit override, so background status can't hijack it.
            CompanionBot(
                size = 140.dp,
                surroundings = MascotSurroundings.Open,
                state = if (winking) BotState.Happy else null
            )
        }
    }
}
