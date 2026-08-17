/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.reader.system.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.presentation.reader.model.ReaderScreenOrientation
import com.skald.ui.common.components.settings.ChipsWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.common.model.ListItem

@Composable
fun ScreenOrientationOption() {
    val settings = LocalSettings.current

    ChipsWithTitle(
        title = stringResource(id = R.string.screen_orientation_option),
        chips = ReaderScreenOrientation.entries.map { item ->
            ListItem(
                item = item,
                title = stringResource(id = item.title),
                selected = item == settings.screenOrientation.value
            )
        },
        onClick = { item ->
            settings.screenOrientation.update(item)
        }
    )
}