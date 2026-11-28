/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(
    listState: LazyListState,
    scrollBehavior: TopAppBarScrollBehavior,
    navigateToGeneralSettings: () -> Unit,
    navigateToMascotSettings: () -> Unit,
    navigateToAppearanceSettings: () -> Unit,
    navigateToReaderSettings: () -> Unit,
    navigateToAiVoiceSettings: () -> Unit,
    navigateToLibrarySettings: () -> Unit,
    navigateToBrowseSettings: () -> Unit,
    navigateToPluginSettings: () -> Unit,
    navigateToAbout: () -> Unit,
    navigateToStart: () -> Unit,
    navigateBack: () -> Unit
) {
    SettingsScaffold(
        listState = listState,
        scrollBehavior = scrollBehavior,
        navigateToGeneralSettings = navigateToGeneralSettings,
        navigateToMascotSettings = navigateToMascotSettings,
        navigateToAppearanceSettings = navigateToAppearanceSettings,
        navigateToReaderSettings = navigateToReaderSettings,
        navigateToAiVoiceSettings = navigateToAiVoiceSettings,
        navigateToLibrarySettings = navigateToLibrarySettings,
        navigateToBrowseSettings = navigateToBrowseSettings,
        navigateToPluginSettings = navigateToPluginSettings,
        navigateToAbout = navigateToAbout,
        navigateToStart = navigateToStart,
        navigateBack = navigateBack
    )
}
