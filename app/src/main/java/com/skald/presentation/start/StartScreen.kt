/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.start

import android.annotation.SuppressLint
import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.parcelize.IgnoredOnParcel
import kotlinx.parcelize.Parcelize
import com.skald.core.data.CoreData
import com.skald.presentation.browse.BrowseScreen
import com.skald.presentation.navigator.Screen
import com.skald.presentation.navigator.StackEvent
import com.skald.presentation.settings.SettingsEvent
import com.skald.presentation.settings.SettingsModel
import com.skald.ui.common.helpers.LocalActivity
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.common.model.ListItem
import com.skald.ui.navigator.LocalNavigator
import com.skald.ui.start.StartContent

@Parcelize
object StartScreen : Screen, Parcelable {

    @IgnoredOnParcel
    const val SETTINGS = "settings"

    @IgnoredOnParcel
    const val GENERAL_SETTINGS = "general_settings"

    @IgnoredOnParcel
    const val APPEARANCE_SETTINGS = "appearance_settings"

    @IgnoredOnParcel
    const val SCAN_SETTINGS = "scan_settings"

    @IgnoredOnParcel
    const val AI_MODELS = "ai_models"

    @IgnoredOnParcel
    const val DONE = "done"

    @SuppressLint("InlinedApi")
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.current
        val settingsModel = hiltViewModel<SettingsModel>()
        val startModel = hiltViewModel<StartModel>()
        val settings = LocalSettings.current
        val activity = LocalActivity.current

        val currentPage = remember { mutableIntStateOf(0) }
        val stackEvent = remember { mutableStateOf(StackEvent.DEFAULT) }

        val languages = remember(settings.language.value) {
            CoreData.languages.map { item ->
                ListItem(
                    item = item,
                    title = item.displayName,
                    selected = item == settings.language.lastValue
                )
            }
        }

        StartContent(
            currentPage = currentPage.intValue,
            stackEvent = stackEvent.value,
            languages = languages,
            updateLanguage = { settingsModel.onEvent(SettingsEvent.OnUpdateLanguage(it)) },
            startModel = startModel,
            navigateForward = {
                if (currentPage.intValue + 1 == 5) {
                    return@StartContent
                }

                stackEvent.value = StackEvent.DEFAULT
                currentPage.intValue += 1
            },
            navigateBack = {
                if ((currentPage.intValue - 1) < 0) {
                    activity.finish()
                } else {
                    stackEvent.value = StackEvent.POP
                    currentPage.intValue -= 1
                }
            },
            navigateToBrowse = {
                navigator.push(
                    BrowseScreen,
                    saveInBackStack = false
                )
                BrowseScreen.refreshListChannel.trySend(Unit)
                settings.showStartScreen.update(false)
            }
        )
    }
}