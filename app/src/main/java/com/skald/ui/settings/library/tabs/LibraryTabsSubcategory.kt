/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("FunctionName")

package com.skald.ui.settings.library.tabs

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.settings.components.SettingsSubcategory
import com.skald.ui.settings.library.tabs.components.LibraryAlwaysShowDefaultTabOption
import com.skald.ui.settings.library.tabs.components.LibraryShowBookCountOption
import com.skald.ui.settings.library.tabs.components.LibraryShowCategoryTabsOption

fun LazyListScope.LibraryTabsSubcategory(
    titleColor: @Composable () -> Color = { MaterialTheme.colorScheme.primary },
    title: @Composable () -> String = { stringResource(id = R.string.tabs_settings) },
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
            LibraryShowCategoryTabsOption()
        }

        item {
            LibraryAlwaysShowDefaultTabOption()
        }

        item {
            LibraryShowBookCountOption()
        }
    }
}