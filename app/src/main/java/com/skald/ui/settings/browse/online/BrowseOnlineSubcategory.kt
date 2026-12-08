/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("FunctionName")

package com.skald.ui.settings.browse.online

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.settings.browse.online.components.LibrarySearchAllSourcesOption
import com.skald.ui.settings.browse.online.components.LibrarySearchOnlineOption
import com.skald.ui.settings.browse.online.components.SourceKeysOption
import com.skald.ui.settings.components.SettingsSubcategory

fun LazyListScope.BrowseOnlineSubcategory(
    titleColor: @Composable () -> Color = { MaterialTheme.colorScheme.primary },
    title: @Composable () -> String = { stringResource(id = R.string.settings_online_search) },
    showTitle: Boolean = true,
    showDivider: Boolean = true
) {
    SettingsSubcategory(
        titleColor = titleColor,
        title = title,
        showTitle = showTitle,
        showDivider = showDivider
    ) {
        item { LibrarySearchOnlineOption() }
        item { LibrarySearchAllSourcesOption() }
        item { SourceKeysOption() }
    }
}
