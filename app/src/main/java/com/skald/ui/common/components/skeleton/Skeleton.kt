/*
 * Skald — loading skeletons and the reduced-motion switch they honour.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.skeleton

import android.provider.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext

/** True when the system animator scale is 0 ("Remove animations"). */
@Composable
fun rememberReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

/**
 * A placeholder block shaped like the content it stands in for. It breathes
 * through opacity only (0.55 → 1, 900 ms), and holds still under reduced motion.
 */
@Composable
fun Skeleton(shape: Shape, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val alpha by if (reduced) {
        remember { androidx.compose.runtime.mutableFloatStateOf(0.8f) }
    } else {
        rememberInfiniteTransition(label = "skeleton").animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "skeleton-alpha"
        )
    }
    Box(
        modifier
            .graphicsLayer { this.alpha = alpha }
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, shape)
    )
}
