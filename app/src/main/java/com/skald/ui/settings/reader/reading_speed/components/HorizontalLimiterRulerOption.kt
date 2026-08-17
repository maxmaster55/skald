/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.reader.reading_speed.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.theme.ExpandingTransition

@Composable
fun HorizontalLimiterRulerOption() {
    val settings = LocalSettings.current

    ExpandingTransition(visible = settings.horizontalLimiter.value) {
        SwitchWithTitle(
            selected = settings.horizontalLimiterRuler.value,
            title = stringResource(id = R.string.horizontal_limiter_ruler_option),
            onClick = {
                settings.horizontalLimiterRuler.update(!settings.horizontalLimiterRuler.lastValue)
            }
        )
    }
}