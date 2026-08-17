/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.reader.system.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SliderWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.theme.ExpandingTransition

@Composable
fun ScreenBrightnessOption() {
    val settings = LocalSettings.current

    ExpandingTransition(visible = settings.customScreenBrightness.value) {
        SliderWithTitle(
            value = settings.screenBrightness.value to "",
            toValue = 100,
            title = stringResource(id = R.string.screen_brightness_option),
            onValueChange = {
                settings.screenBrightness.update(it)
            }
        )
    }
}