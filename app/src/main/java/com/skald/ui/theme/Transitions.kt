/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.theme

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import com.skald.ui.common.components.common.AnimatedVisibility

object Transitions {
    val DefaultTransitionIn = fadeIn(tween(SkaldTokens.openMs, easing = SkaldTokens.easeOut)) +
            scaleIn(tween(SkaldTokens.openMs, easing = SkaldTokens.easeOut), initialScale = 0.96f)
    val DefaultTransitionOut = fadeOut(tween(SkaldTokens.closeMs, easing = SkaldTokens.easeIn))

    val FadeTransitionIn = fadeIn(tween(SkaldTokens.fadeMs, easing = SkaldTokens.easeOut)) +
            scaleIn(tween(SkaldTokens.fadeMs, easing = SkaldTokens.easeOut), initialScale = 0.96f)
    val FadeTransitionOut = fadeOut(tween(SkaldTokens.closeMs, easing = SkaldTokens.easeIn))

    // Grow/fade in place — never slide in from off-screen.
    val SlidingTransitionIn = FadeTransitionIn
    val BackSlidingTransitionIn = FadeTransitionIn
    val SlidingTransitionOut = FadeTransitionOut
    val BackSlidingTransitionOut = FadeTransitionOut

    val NoEnterAnimation = fadeIn(tween(0))
    val NoExitAnimation = fadeOut(tween(0))
}

@Composable
fun DefaultTransition(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = Transitions.DefaultTransitionIn,
        exit = Transitions.DefaultTransitionOut
    ) {
        content()
    }
}

@Composable
fun SlidingTransition(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(SkaldTokens.openMs, easing = SkaldTokens.easeOut)) +
                scaleIn(tween(SkaldTokens.openMs, easing = SkaldTokens.easeOut), initialScale = 0.96f),
        exit = fadeOut(tween(SkaldTokens.closeMs, easing = SkaldTokens.easeIn)),
        content = content
    )
}

@Composable
fun ExpandingTransition(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = expandVertically(tween(SkaldTokens.openMs, easing = SkaldTokens.easeOut)) +
                fadeIn(tween(SkaldTokens.openMs, easing = SkaldTokens.easeOut)),
        exit = shrinkVertically(tween(SkaldTokens.closeMs, easing = SkaldTokens.easeIn)) +
                fadeOut(tween(SkaldTokens.closeMs, easing = SkaldTokens.easeIn)),
        content = content
    )
}

@Composable
fun HorizontalExpandingTransition(
    visible: Boolean,
    startDirection: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val enterAnimation = remember(startDirection) {
        if (startDirection) expandHorizontally(expandFrom = Alignment.Start) + fadeIn() + slideInHorizontally { -it }
        else expandHorizontally() + fadeIn() + slideInHorizontally { it }
    }
    val exitAnimation = remember(startDirection) {
        if (startDirection) shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut() + slideOutHorizontally { -it }
        else shrinkHorizontally() + fadeOut() + slideOutHorizontally { it }
    }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = enterAnimation,
        exit = exitAnimation
    ) {
        content()
    }
}

@Composable
fun FadeTransitionPreservingSpace(
    visible: Boolean,
    modifier: Modifier = Modifier,
    animationSpec: AnimationSpec<Float> = tween(durationMillis = 300, easing = EaseInOut),
    content: @Composable () -> Unit
) {
    val alpha by animateFloatAsState(
        if (visible) 1f else 0f,
        label = "",
        animationSpec = animationSpec
    )

    Box(modifier = modifier.alpha(alpha)) {
        content.invoke()
    }
}