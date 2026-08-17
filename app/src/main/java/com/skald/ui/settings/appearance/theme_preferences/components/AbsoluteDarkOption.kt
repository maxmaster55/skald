/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.appearance.theme_preferences.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.theme.ExpandingTransition

@Composable
fun AbsoluteDarkOption() {
    val settings = LocalSettings.current
    val context = LocalContext.current

    ExpandingTransition(
        visible = settings.pureDark.value.isPureDark(context)
                && settings.darkTheme.value.isDark()
    ) {
        SwitchWithTitle(
            selected = settings.absoluteDark.value,
            title = stringResource(id = R.string.absolute_dark_option),
            description = stringResource(id = R.string.absolute_dark_option_desc),
            onClick = {
                settings.absoluteDark.update(!settings.absoluteDark.lastValue)
            }
        )
    }
}