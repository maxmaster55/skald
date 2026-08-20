/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.common

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme

/**
 * Three dots that pulse in sequence — the universal "model is working" signal.
 *
 * Uses an infinite transition so the motion never stops while generation runs.
 * Staggered by a phase offset per dot so they never sync up, which reads as
 * continuous thought rather than a mechanical loop.
 * Kept small (6.dp dots, ~24.dp wide) so it sits inside a chat bubble without
 * changing the bubble's height when the real answer arrives.
 */
@Composable
fun ThinkingIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
) {
    val infiniteTransition = rememberInfiniteTransition(label = "")
    val DotCount = 3
    val AnimationDuration = 600 // ms per full pulse
    val StaggerDelay = AnimationDuration / DotCount // ms between dots

    // Each dot animates scale and alpha on the same timeline, offset by its index.
    val dots = (0 until DotCount).map { index ->
        val phaseOffset = (index * StaggerDelay).toFloat()
        val scale by infiniteTransition.animateFloat(
            initialValue = 0.5f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = AnimationDuration,
                    delayMillis = phaseOffset.toInt(),
                    easing = { t ->
                        // Ease in-out for a calm, breathing feel
                        if (t < 0.5f) 2 * t * t else 1 - 2 * (1 - t) * (1 - t)
                    }
                ),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "thinkingDotScale$index"
        )
        val alpha by infiniteTransition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = AnimationDuration,
                    delayMillis = phaseOffset.toInt(),
                    easing = { t ->
                        if (t < 0.5f) 2 * t * t else 1 - 2 * (1 - t) * (1 - t)
                    }
                ),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "thinkingDotAlpha$index"
        )
        Pair(scale, alpha)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        dots.forEach { (scale, alpha) ->
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                    }
                    .background(color, androidx.compose.foundation.shape.CircleShape)
            )
            Spacer(Modifier.width(4.dp))
        }
    }
}