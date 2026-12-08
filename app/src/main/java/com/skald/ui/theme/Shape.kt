/*
 * Skald — Direction A shapes: pills are height/2, nested corners are outer − gap.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI

val SkaldShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

object Pill {
    /** A true pill: radius is exactly half the height, never a 999 sentinel. */
    fun shape(height: Dp) = RoundedCornerShape(height / 2)

    /**
     * Horizontal padding for the text end of a pill. A round end eats
     * radius × (1 − π/4) of optical width, so it gets that much back.
     */
    fun textEndPadding(height: Dp, base: Dp): Dp = base + height / 2 * (1 - PI / 4).toFloat()
}

/**
 * Radius for a shape nested `gap` inside a parent of radius `outer`:
 * outer − gap keeps the two curves concentric, floored at outer / 2 so the
 * child never looks square inside a round parent.
 */
fun nestedRadius(outer: Dp, gap: Dp): Dp = maxOf(outer - gap, outer / 2)
