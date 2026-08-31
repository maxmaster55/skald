/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.settings

import android.os.Parcelable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import com.skald.presentation.about.AboutScreen
import com.skald.presentation.navigator.Screen
import com.skald.presentation.start.StartScreen
import com.skald.ui.common.components.top_bar.collapsibleTopAppBarScrollBehavior
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.navigator.LocalNavigator
import com.skald.ui.settings.SettingsContent
import kotlinx.parcelize.Parcelize

/** Root settings destination: same content as [SettingsScreen], without a fake back affordance. */
@Parcelize
data object SettingsTabScreen : Screen, Parcelable {
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.current
        val settings = LocalSettings.current
        val (scrollBehavior, listState) = TopAppBarDefaults.collapsibleTopAppBarScrollBehavior()
        SettingsContent(
            listState = listState,
            scrollBehavior = scrollBehavior,
            navigateToGeneralSettings = { navigator.push(GeneralSettingsScreen) },
            navigateToMascotSettings = { navigator.push(MascotSettingsScreen) },
            navigateToAppearanceSettings = { navigator.push(AppearanceSettingsScreen) },
            navigateToReaderSettings = { navigator.push(ReaderSettingsScreen) },
            navigateToAiVoiceSettings = { navigator.push(AiVoiceSettingsScreen) },
            navigateToLibrarySettings = { navigator.push(LibrarySettingsScreen) },
            navigateToBrowseSettings = { navigator.push(BrowseSettingsScreen) },
            navigateToAbout = { navigator.push(AboutScreen) },
            navigateToStart = {
                settings.showStartScreen.update(true)
                navigator.push(StartScreen, saveInBackStack = false)
            },
            navigateBack = {},
            showBack = false
        )
    }
}
