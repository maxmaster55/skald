/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.helpers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.skald.data.settings.SettingsManager

val LocalSettings = staticCompositionLocalOf<SettingsManager> {
    error("No settings provided")
}

@Composable
fun ProvideSettings(settings: SettingsManager, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSettings provides settings) {
        content()
    }
}