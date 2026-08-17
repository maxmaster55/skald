/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.reader.system.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings

@Composable
fun CustomScreenBrightnessOption() {
    val settings = LocalSettings.current

    SwitchWithTitle(
        selected = settings.customScreenBrightness.value,
        title = stringResource(id = R.string.custom_screen_brightness_option),
        onClick = {
            settings.customScreenBrightness.update(!settings.customScreenBrightness.lastValue)
        }
    )
}