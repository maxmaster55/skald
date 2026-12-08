/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.refresh

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.pullrefresh.PullRefreshState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.maxmaster.materialmascot.live.BotStage
import com.skald.presentation.mascot.MascotMeaning
import com.skald.ui.main.CompanionBot
import com.skald.ui.main.MascotSurroundings
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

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
    refreshState: PullRefreshState
) {
    // The finish beat is detected here rather than passed in: both call sites
    // only know "refreshing or not", and every one of them forgot to report
    // completion, so the celebration never used to fire at all.
    // A cached library refresh can finish in 40 ms. Following that verbatim
    // flashes the chip on and off before the eye can register it, which is
    // what made refreshing look broken rather than fast. The busy state is
    // held for a minimum beat measured from when it started, then hands over
    // to the finish smile.
    var busy by remember { mutableStateOf(false) }
    var celebrating by remember { mutableStateOf(false) }
    var startedAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            // A refresh starting mid-celebration takes the stage back.
            celebrating = false
            startedAt = System.currentTimeMillis()
            busy = true
        } else if (busy) {
            // Only this branch delays, and only on a transition that cannot
            // be cancelled by another key change — a second refresh would set
            // isRefreshing back to true and restart the effect anyway.
            val remaining = MIN_SPIN_MS - (System.currentTimeMillis() - startedAt)
            if (remaining > 0) delay(remaining)
            busy = false
            celebrating = true
            delay(CELEBRATE_MS)
            celebrating = false
        }
    }

    val settled = busy || celebrating
    val visible = settled || refreshState.progress > 0.02f

    // The bot energizes with the drag (saturating at ~30% pull) instead of
    // popping in fully formed, so the chip feels attached to the finger.
    val pullScale = 1f + ((refreshState.progress - 0.02f) / 0.28f)
        .coerceIn(0f, 1f) * 0.12f

    // Release drops `progress` straight to zero, so following it verbatim
    // snapped the chip back under the status bar the instant you let go.
    // Once refreshing starts it rests at a fixed height instead, and the
    // change is animated so the hand-off from finger to spinner is smooth.
    val targetOffset = if (settled) {
        RESTING_OFFSET
    } else {
        (refreshState.progress.coerceIn(0f, 1f) * MAX_DRAG_OFFSET.value).dp
    }
    val offsetY by animateDpAsState(
        targetValue = targetOffset,
        animationSpec = tween(220),
        label = "refreshOffset"
    )

    if (visible) {
        DisposableEffect(Unit) {
            val stageClaim = BotStage.enter()
            onDispose { BotStage.exit(stageClaim) }
        }
    }
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier
            .align(Alignment.TopCenter)
            // Clear the status bar AND ride down with the pull gesture like
            // the stock PullRefreshIndicator did — otherwise the launcher-
            // edge clips the bot's head mid-drag.
            .statusBarsPadding()
            .offset { IntOffset(0, offsetY.toPx().roundToInt()) },
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.5f, animationSpec = tween(180)),
        exit = fadeOut(tween(200)) + scaleOut(targetScale = 0.5f, animationSpec = tween(200))
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            tonalElevation = 3.dp,
            shadowElevation = 2.dp,
            modifier = Modifier.padding(top = 12.dp)
        ) {
            // Zero-range scrollable so this overlay joins nested scrolling: drags
            // that start here forward up to the Scaffold's pullRefresh connection
            // (no scrollable in the hit-chain otherwise), while taps stay taps.
            Box(Modifier.verticalScroll(rememberScrollState())) {
                CompanionBot(
                    size = 40.dp,
                    surroundings = MascotSurroundings.BesideText,
                    state = when {
                        celebrating -> MascotMeaning.Pleased.state
                        busy -> MascotMeaning.Downloading.state
                        // Mid-drag the bot just rides the finger. Running the
                        // fetching loop here made the pull look like it had
                        // already started fetching before you let go.
                        else -> MascotMeaning.Resting.state
                    },
                    modifier = Modifier
                        .padding(4.dp)
                        .scale(pullScale)
                )
            }
        }
    }
}

/**
 * Shortest time the busy animation is shown, however fast the data lands.
 * One full comet beat, so the animation reads as an animation.
 */
private const val MIN_SPIN_MS = 900L

/** How long the bot smiles after a refresh lands. */
private const val CELEBRATE_MS = 900L

/** Where the chip sits while the refresh actually runs. */
private val RESTING_OFFSET = 32.dp

/** Cap on how far the chip rides down; over-pull past this does not move it. */
private val MAX_DRAG_OFFSET = 48.dp
