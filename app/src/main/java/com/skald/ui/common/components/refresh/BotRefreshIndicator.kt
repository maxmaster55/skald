/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.refresh

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.live.BotStage
import com.skald.ui.main.CompanionBot

/**
 * THE refresh indicator of the app: the companion itself, in a small round
 * chip at the top center. Every pull-to-refresh surface (library, browse,
 * history, ...) renders this instead of a stock spinner, so refreshing looks
 * and feels the same everywhere.
 *
 * While it is visible it claims the stage, so the floating status pill steps
 * aside — one bot per screen, even mid-refresh.
 */
@OptIn(ExperimentalMaterialApi::class)
@Composable
fun BoxScope.BotRefreshIndicator(
    isRefreshing: Boolean,
    refreshState: PullRefreshState,
    justFinished: Boolean = false
) {
    val visible = isRefreshing || refreshState.progress > 0.02f
    if (visible) {
        DisposableEffect(Unit) {
            BotStage.enter()
            onDispose { BotStage.exit() }
        }
    }
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.TopCenter),
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.5f, animationSpec = tween(180)),
        exit = fadeOut(tween(200)) + scaleOut(targetScale = 0.5f, animationSpec = tween(200))
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            tonalElevation = 3.dp,
            shadowElevation = 2.dp,
            modifier = Modifier.padding(top = 6.dp)
        ) {
            CompanionBot(
                size = 40.dp,
                state = when {
                    justFinished -> BotState.Happy
                    else -> BotState.Comet
                }
            )
        }
    }
}
