/*
 * Skald — Direction A type: Figtree for UI, Literata for reading and cover titles.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import com.skald.R

private val variableWeights = listOf(
    FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold
)

@OptIn(ExperimentalTextApi::class)
private fun variableFamily(resId: Int) = FontFamily(
    variableWeights.map { weight ->
        Font(
            resId = resId,
            weight = weight,
            variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
        )
    }
)

val FigtreeFamily = variableFamily(R.font.figtree_variable)
val LiterataFamily = variableFamily(R.font.literata_variable)

/** Numbers that tick or sit in columns: tabular figures so digits do not jitter. */
const val TABULAR_FIGURES = "tnum"

private fun TextStyle.ui(weight: FontWeight, tracking: Float = 0f) = copy(
    fontFamily = FigtreeFamily,
    fontWeight = weight,
    letterSpacing = tracking.em
)

private val base = Typography()

val SkaldTypography = Typography(
    displayLarge = base.displayLarge.ui(FontWeight.ExtraBold, -0.02f),
    displayMedium = base.displayMedium.ui(FontWeight.ExtraBold, -0.02f),
    displaySmall = base.displaySmall.ui(FontWeight.ExtraBold, -0.02f),
    headlineLarge = base.headlineLarge.ui(FontWeight.ExtraBold, -0.02f),
    headlineMedium = base.headlineMedium.ui(FontWeight.ExtraBold, -0.02f),
    headlineSmall = base.headlineSmall.ui(FontWeight.ExtraBold, -0.015f),
    titleLarge = base.titleLarge.ui(FontWeight.ExtraBold, -0.01f),
    titleMedium = base.titleMedium.ui(FontWeight.ExtraBold),
    titleSmall = base.titleSmall.ui(FontWeight.Bold),
    bodyLarge = base.bodyLarge.ui(FontWeight.Normal),
    bodyMedium = base.bodyMedium.ui(FontWeight.Normal),
    bodySmall = base.bodySmall.ui(FontWeight.Normal),
    labelLarge = base.labelLarge.ui(FontWeight.Bold, 0.01f).copy(fontFeatureSettings = TABULAR_FIGURES),
    labelMedium = base.labelMedium.ui(FontWeight.Bold).copy(fontFeatureSettings = TABULAR_FIGURES),
    labelSmall = base.labelSmall.ui(FontWeight.ExtraBold, 0.08f).copy(fontFeatureSettings = TABULAR_FIGURES),
)
