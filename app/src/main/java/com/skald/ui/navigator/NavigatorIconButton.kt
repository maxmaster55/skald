/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.navigator

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import com.skald.R
import com.skald.presentation.settings.SettingsScreen
import com.skald.ui.common.components.common.IconButton

/**
 * Persistent, single-tap entry point into Settings, shown in the top bar of
 * every main tab (Library, History, Browse). Settings used to be reachable
 * only through a hidden "more" overflow sheet; surfacing it directly here
 * makes it discoverable without extra taps. About/Info lives inside
 * Settings itself.
 */
@Composable
fun NavigatorIconButton() {
    val navigator = LocalNavigator.current

    IconButton(
        icon = Icons.Default.Settings,
        contentDescription = R.string.settings_screen,
        disableOnClick = false
    ) {
        navigator.push(SettingsScreen)
    }
}
