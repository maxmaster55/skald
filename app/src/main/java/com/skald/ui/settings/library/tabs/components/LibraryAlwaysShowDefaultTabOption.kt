/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.library.tabs.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings

@Composable
fun LibraryAlwaysShowDefaultTabOption() {
    val settings = LocalSettings.current

    SwitchWithTitle(
        selected = settings.libraryShowDefaultTab.value,
        title = stringResource(id = R.string.always_show_default_tab_option),
        onClick = {
            settings.libraryShowDefaultTab.update(!settings.libraryShowDefaultTab.lastValue)
        }
    )
}