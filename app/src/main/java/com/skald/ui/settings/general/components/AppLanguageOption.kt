/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.general.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import com.skald.R
import com.skald.core.data.CoreData
import com.skald.presentation.settings.SettingsEvent
import com.skald.presentation.settings.SettingsModel
import com.skald.ui.common.components.settings.ChipsWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.common.model.ListItem

@Composable
fun AppLanguageOption() {
    val settingsModel = hiltViewModel<SettingsModel>()
    val settings = LocalSettings.current

    ChipsWithTitle(
        title = stringResource(id = R.string.language_option),
        chips = CoreData.languages.map { item ->
            ListItem(
                item = item,
                title = item.displayName,
                selected = item == settings.language.value
            )
        },
        onClick = { item ->
            settingsModel.onEvent(SettingsEvent.OnUpdateLanguage(item))
        }
    )
}