/*
 * Skald — Peach Sorbet palette (Direction A "Up Next").
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.theme.color

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Greys are tinted toward the peach hue (OKLCH chroma 0.012–0.02, hue 40–50):
// bg oklch(.985 .012 50), surface (.955 .016 50), surface-2 (.92 .018 50),
// line (.86 .016 50), text (.25 .02 40), text-2 (.47 .02 40).
// Dark has its own warm tint at hue 45 rather than an inversion of light.
// Contrast: primary/on-primary 5.04:1 light, 5.05:1 dark; text-2 on surface 6.0:1.

private val peachLight = lightColorScheme(
    primary = Color(0xFFB5452E),
    onPrimary = Color(0xFFFFF4EF),
    primaryContainer = Color(0xFFFFD6C2),
    onPrimaryContainer = Color(0xFF7A2E1E),
    inversePrimary = Color(0xFFFFA98A),
    secondary = Color(0xFF765A50),
    onSecondary = Color(0xFFFFF4EF),
    secondaryContainer = Color(0xFFF4DDD3),
    onSecondaryContainer = Color(0xFF2E1A13),
    tertiary = Color(0xFF6E5A2E),
    onTertiary = Color(0xFFFFF4EF),
    tertiaryContainer = Color(0xFFF8E0B0),
    onTertiaryContainer = Color(0xFF3D2E0A),
    background = Color(0xFFFFF8F3),
    onBackground = Color(0xFF2A1E1A),
    surface = Color(0xFFFFF8F3),
    onSurface = Color(0xFF2A1E1A),
    surfaceVariant = Color(0xFFEFE1DA),
    onSurfaceVariant = Color(0xFF655752),
    surfaceTint = Color(0xFFB5452E),
    inverseSurface = Color(0xFF3A2E2A),
    inverseOnSurface = Color(0xFFFAEDE7),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFF4EF),
    errorContainer = Color(0xFFFFDAD4),
    onErrorContainer = Color(0xFF5C0F08),
    outline = Color(0xFF857671),
    outlineVariant = Color(0xFFDACEC8),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFF8F3),
    surfaceDim = Color(0xFFE6D8D2),
    surfaceContainerLowest = Color(0xFFFFFCFA),
    surfaceContainerLow = Color(0xFFFCF2ED),
    surfaceContainer = Color(0xFFFAEDE7),
    surfaceContainerHigh = Color(0xFFF4E6E0),
    surfaceContainerHighest = Color(0xFFEFE1DA),
)

private val peachDark = darkColorScheme(
    primary = Color(0xFFFFA98A),
    onPrimary = Color(0xFF7A2E1E),
    primaryContainer = Color(0xFF7A2E1E),
    onPrimaryContainer = Color(0xFFFFD6C2),
    inversePrimary = Color(0xFFB5452E),
    secondary = Color(0xFFE3BFB2),
    onSecondary = Color(0xFF3D2A23),
    secondaryContainer = Color(0xFF4A3730),
    onSecondaryContainer = Color(0xFFF6E0D7),
    tertiary = Color(0xFFE2C78F),
    onTertiary = Color(0xFF3D2E0A),
    tertiaryContainer = Color(0xFF574516),
    onTertiaryContainer = Color(0xFFFFE7B3),
    background = Color(0xFF150E0A),
    onBackground = Color(0xFFF6ECE7),
    surface = Color(0xFF150E0A),
    onSurface = Color(0xFFF6ECE7),
    surfaceVariant = Color(0xFF312622),
    onSurfaceVariant = Color(0xFFBAAEA8),
    surfaceTint = Color(0xFF2F1810),
    inverseSurface = Color(0xFFF6ECE7),
    inverseOnSurface = Color(0xFF2A1E1A),
    error = Color(0xFFFFB4A9),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD4),
    outline = Color(0xFF8C807A),
    outlineVariant = Color(0xFF453B36),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF3D322E),
    surfaceDim = Color(0xFF150E0A),
    surfaceContainerLowest = Color(0xFF100A07),
    surfaceContainerLow = Color(0xFF1B1310),
    surfaceContainer = Color(0xFF211814),
    surfaceContainerHigh = Color(0xFF2A1F1B),
    surfaceContainerHighest = Color(0xFF312622),
)

fun peachTheme(isDark: Boolean): ColorScheme = if (isDark) peachDark else peachLight
