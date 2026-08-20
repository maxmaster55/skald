/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("FunctionName")

package com.skald.ui.settings.appearance.colors

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.settings.appearance.colors.components.ColorPresetAutoThemeOption
import com.skald.ui.settings.appearance.colors.components.ColorPresetOption
import com.skald.ui.settings.appearance.colors.components.FastColorPresetChangeOption
import com.skald.ui.settings.appearance.colors.components.HighlightedReadingAlphaOption
import com.skald.ui.settings.components.SettingsSubcategory

fun LazyListScope.ColorsSubcategory(
    titleColor: @Composable () -> Color = { MaterialTheme.colorScheme.primary },
    title: @Composable () -> String = { stringResource(id = R.string.colors_appearance_settings) },
    backgroundColor: @Composable () -> Color = { MaterialTheme.colorScheme.surfaceContainerLow },
    showTitle: Boolean = true,
    showDivider: Boolean = true
) {
    SettingsSubcategory(
        titleColor = titleColor,
        title = title,
        showTitle = showTitle,
        showDivider = showDivider
    ) {
        item {
            ColorPresetAutoThemeOption()
        }

        item {
            ColorPresetOption(
                backgroundColor = backgroundColor.invoke()
            )
        }

        item {
            FastColorPresetChangeOption()
        }

        item {
            HighlightedReadingAlphaOption()
        }
    }
}