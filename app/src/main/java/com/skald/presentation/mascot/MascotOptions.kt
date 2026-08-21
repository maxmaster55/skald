package com.skald.presentation.mascot

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

enum class MascotColorOption { THEME, MINT, SUNSET, LAVENDER }
enum class MascotStyleOption { BOOK_WISP, SPARK, CIRCLE, SOFT_BLOB, HEXAGON, TRIANGLE }
enum class MascotExpressionOption {
    CURIOUS,
    HAPPY,
    SLEEPY,
    SAD,
    ALERT,
    ERROR,
    FOCUSED,
    THINKING,
    EXCITED,
    SUCCESS,
    CONFUSED
}

/** User-facing animation intensity; reactive states add a bounded boost. */
enum class MascotMotionOption(val scale: Float) {
    CALM(0.65f),
    LIVELY(1.0f),
    WILD(1.5f)
}

fun MascotColorOption.colorFor(scheme: ColorScheme): Color = when (this) {
    MascotColorOption.THEME -> scheme.primary
    MascotColorOption.MINT -> Color(0xFF2F8F83)
    MascotColorOption.SUNSET -> Color(0xFFC66A3D)
    MascotColorOption.LAVENDER -> Color(0xFF8064B8)
}
