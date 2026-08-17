/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.reader.misc.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings

@Composable
fun KeepScreenOnOption() {
    val settings = LocalSettings.current

    SwitchWithTitle(
        selected = settings.keepScreenOn.value,
        title = stringResource(id = R.string.keep_screen_on_option),
        onClick = {
            settings.keepScreenOn.update(!settings.keepScreenOn.lastValue)
        }
    )
}