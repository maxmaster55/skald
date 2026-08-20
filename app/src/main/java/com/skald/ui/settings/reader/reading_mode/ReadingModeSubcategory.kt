/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("FunctionName")

package com.skald.ui.settings.reader.reading_mode

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.settings.components.SettingsSubcategory
import com.skald.ui.settings.reader.reading_mode.components.HorizontalGestureAlphaAnimOption
import com.skald.ui.settings.reader.reading_mode.components.HorizontalGestureDisableScrollingOption
import com.skald.ui.settings.reader.reading_mode.components.HorizontalGestureOption
import com.skald.ui.settings.reader.reading_mode.components.HorizontalGesturePullAnimOption
import com.skald.ui.settings.reader.reading_mode.components.HorizontalGestureScrollOption
import com.skald.ui.settings.reader.reading_mode.components.HorizontalGestureSensitivityOption
import com.skald.ui.settings.reader.reading_mode.components.ReadingModeOption

fun LazyListScope.ReadingModeSubcategory(
    titleColor: @Composable () -> Color = { MaterialTheme.colorScheme.primary },
    title: @Composable () -> String = { stringResource(id = R.string.reading_mode_reader_settings) },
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
            ReadingModeOption()
        }

        item {
            HorizontalGestureOption()
        }

        item {
            HorizontalGestureScrollOption()
        }

        item {
            HorizontalGestureSensitivityOption()
        }

        item {
            HorizontalGesturePullAnimOption()
        }

        item {
            HorizontalGestureAlphaAnimOption()
        }

        item {
            HorizontalGestureDisableScrollingOption()
        }
    }
}