/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.theme.color

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Lampblack Folio — default Skald world.
 * Cool graphite chrome (not cream paper). Prussian ink on light,
 * lamp-brass on dark. Reader paper/sepia live in ColorPreset, not here.
 */
private val primaryLight = Color(0xFF1F3A5F)
private val onPrimaryLight = Color(0xFFF4F6F8)
private val primaryContainerLight = Color(0xFFD5DDE8)
private val onPrimaryContainerLight = Color(0xFF0E1A2C)
private val secondaryLight = Color(0xFF5C5F66)
private val onSecondaryLight = Color(0xFFFFFFFF)
private val secondaryContainerLight = Color(0xFFE2E3E7)
private val onSecondaryContainerLight = Color(0xFF1A1C1E)
private val tertiaryLight = Color(0xFF8A6A3A)
private val onTertiaryLight = Color(0xFFFFFFFF)
private val tertiaryContainerLight = Color(0xFFF0E4CC)
private val onTertiaryContainerLight = Color(0xFF2A1F0C)
private val errorLight = Color(0xFFBA1A1A)
private val onErrorLight = Color(0xFFFFFFFF)
private val errorContainerLight = Color(0xFFFFDAD6)
private val onErrorContainerLight = Color(0xFF410002)
private val backgroundLight = Color(0xFFEEF0F2)
private val onBackgroundLight = Color(0xFF1A1C1E)
private val surfaceLight = Color(0xFFEEF0F2)
private val onSurfaceLight = Color(0xFF1A1C1E)
private val surfaceVariantLight = Color(0xFFDDE0E4)
private val onSurfaceVariantLight = Color(0xFF44474C)
private val outlineLight = Color(0xFF74777C)
private val outlineVariantLight = Color(0xFFC4C7CB)
private val scrimLight = Color(0xFF000000)
private val inverseSurfaceLight = Color(0xFF2F3133)
private val inverseOnSurfaceLight = Color(0xFFF0F1F3)
private val inversePrimaryLight = Color(0xFFB7C7DC)
private val surfaceDimLight = Color(0xFFDCDDE0)
private val surfaceBrightLight = Color(0xFFEEF0F2)
private val surfaceContainerLowestLight = Color(0xFFFFFFFF)
private val surfaceContainerLowLight = Color(0xFFE8EAED)
private val surfaceContainerLight = Color(0xFFE4E6E9)
private val surfaceContainerHighLight = Color(0xFFDEE0E3)
private val surfaceContainerHighestLight = Color(0xFFD8DADC)

private val primaryDark = Color(0xFFC4A574)
private val onPrimaryDark = Color(0xFF1A140C)
private val primaryContainerDark = Color(0xFF2A3340)
private val onPrimaryContainerDark = Color(0xFFE4D5B8)
private val secondaryDark = Color(0xFFB4B7BE)
private val onSecondaryDark = Color(0xFF1A1C1E)
private val secondaryContainerDark = Color(0xFF2C3036)
private val onSecondaryContainerDark = Color(0xFFD8DADE)
private val tertiaryDark = Color(0xFFC4A574)
private val onTertiaryDark = Color(0xFF1A140C)
private val tertiaryContainerDark = Color(0xFF3A3224)
private val onTertiaryContainerDark = Color(0xFFE8D9B8)
private val errorDark = Color(0xFFFFB4AB)
private val onErrorDark = Color(0xFF690005)
private val errorContainerDark = Color(0xFF93000A)
private val onErrorContainerDark = Color(0xFFFFDAD6)
private val backgroundDark = Color(0xFF0E1114)
private val onBackgroundDark = Color(0xFFE2E2E4)
private val surfaceDark = Color(0xFF0E1114)
private val onSurfaceDark = Color(0xFFE2E2E4)
private val surfaceVariantDark = Color(0xFF44474C)
private val onSurfaceVariantDark = Color(0xFFC4C7CB)
private val outlineDark = Color(0xFF8E9196)
private val outlineVariantDark = Color(0xFF44474C)
private val scrimDark = Color(0xFF000000)
private val inverseSurfaceDark = Color(0xFFE2E2E4)
private val inverseOnSurfaceDark = Color(0xFF2F3133)
private val inversePrimaryDark = Color(0xFF1F3A5F)
private val surfaceDimDark = Color(0xFF0E1114)
private val surfaceBrightDark = Color(0xFF2C3036)
private val surfaceContainerLowestDark = Color(0xFF090B0D)
private val surfaceContainerLowDark = Color(0xFF161A1E)
private val surfaceContainerDark = Color(0xFF1A1E22)
private val surfaceContainerHighDark = Color(0xFF24282C)
private val surfaceContainerHighestDark = Color(0xFF2F3338)

@Composable
fun folioTheme(isDark: Boolean): ColorScheme {
    return if (isDark) {
        darkColorScheme(
            primary = primaryDark,
            onPrimary = onPrimaryDark,
            primaryContainer = primaryContainerDark,
            onPrimaryContainer = onPrimaryContainerDark,
            secondary = secondaryDark,
            onSecondary = onSecondaryDark,
            secondaryContainer = secondaryContainerDark,
            onSecondaryContainer = onSecondaryContainerDark,
            tertiary = tertiaryDark,
            onTertiary = onTertiaryDark,
            tertiaryContainer = tertiaryContainerDark,
            onTertiaryContainer = onTertiaryContainerDark,
            error = errorDark,
            onError = onErrorDark,
            errorContainer = errorContainerDark,
            onErrorContainer = onErrorContainerDark,
            background = backgroundDark,
            onBackground = onBackgroundDark,
            surface = surfaceDark,
            onSurface = onSurfaceDark,
            surfaceVariant = surfaceVariantDark,
            onSurfaceVariant = onSurfaceVariantDark,
            outline = outlineDark,
            outlineVariant = outlineVariantDark,
            scrim = scrimDark,
            inverseSurface = inverseSurfaceDark,
            inverseOnSurface = inverseOnSurfaceDark,
            inversePrimary = inversePrimaryDark,
            surfaceDim = surfaceDimDark,
            surfaceBright = surfaceBrightDark,
            surfaceContainerLowest = surfaceContainerLowestDark,
            surfaceContainerLow = surfaceContainerLowDark,
            surfaceContainer = surfaceContainerDark,
            surfaceContainerHigh = surfaceContainerHighDark,
            surfaceContainerHighest = surfaceContainerHighestDark,
        )
    } else {
        lightColorScheme(
            primary = primaryLight,
            onPrimary = onPrimaryLight,
            primaryContainer = primaryContainerLight,
            onPrimaryContainer = onPrimaryContainerLight,
            secondary = secondaryLight,
            onSecondary = onSecondaryLight,
            secondaryContainer = secondaryContainerLight,
            onSecondaryContainer = onSecondaryContainerLight,
            tertiary = tertiaryLight,
            onTertiary = onTertiaryLight,
            tertiaryContainer = tertiaryContainerLight,
            onTertiaryContainer = onTertiaryContainerLight,
            error = errorLight,
            onError = onErrorLight,
            errorContainer = errorContainerLight,
            onErrorContainer = onErrorContainerLight,
            background = backgroundLight,
            onBackground = onBackgroundLight,
            surface = surfaceLight,
            onSurface = onSurfaceLight,
            surfaceVariant = surfaceVariantLight,
            onSurfaceVariant = onSurfaceVariantLight,
            outline = outlineLight,
            outlineVariant = outlineVariantLight,
            scrim = scrimLight,
            inverseSurface = inverseSurfaceLight,
            inverseOnSurface = inverseOnSurfaceLight,
            inversePrimary = inversePrimaryLight,
            surfaceDim = surfaceDimLight,
            surfaceBright = surfaceBrightLight,
            surfaceContainerLowest = surfaceContainerLowestLight,
            surfaceContainerLow = surfaceContainerLowLight,
            surfaceContainer = surfaceContainerLight,
            surfaceContainerHigh = surfaceContainerHighLight,
            surfaceContainerHighest = surfaceContainerHighestLight,
        )
    }
}
