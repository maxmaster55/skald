/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Lampblack Folio tokens. 4dp grid. Motion grows in place (never slides
 * in from off-screen). Open ~400ms, close ~200ms (ui-principles #2 /
 * ux-motion #8/#18).
 */
object SkaldTokens {
    val space1 = 4.dp
    val space2 = 8.dp
    val space3 = 12.dp
    val space4 = 16.dp
    val space5 = 20.dp
    val space6 = 24.dp
    val space8 = 32.dp

    val coverRadius = 10.dp
    val controlRadius = 8.dp
    val sheetRadius = 20.dp

    const val pressMs = 120
    const val fadeMs = 160
    const val openMs = 400
    const val closeMs = 200
    const val staggerMs = 40

    val easeOut: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    val easeIn: Easing = CubicBezierEasing(0.7f, 0f, 0.84f, 0f)
    val easeInOut: Easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

    fun <T> openSpec() = tween<T>(durationMillis = openMs, easing = easeOut)
    fun <T> closeSpec() = tween<T>(durationMillis = closeMs, easing = easeIn)
    fun <T> fadeSpec() = tween<T>(durationMillis = fadeMs, easing = FastOutSlowInEasing)
}

val SkaldShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(20.dp),
)
