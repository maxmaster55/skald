/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.reader.reading_mode.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.presentation.reader.model.ReaderHorizontalGesture
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.theme.ExpandingTransition

@Composable
fun HorizontalGestureDisableScrollingOption() {
    val settings = LocalSettings.current

    ExpandingTransition(
        visible = when (settings.horizontalGesture.value) {
            ReaderHorizontalGesture.OFF -> false
            else -> true
        }
    ) {
        SwitchWithTitle(
            selected = settings.horizontalGestureDisableScrolling.value,
            title = stringResource(id = R.string.horizontal_gesture_disable_scrolling_option),
            description = stringResource(id = R.string.horizontal_gesture_disable_scrolling_option_desc),
            onClick = {
                settings.horizontalGestureDisableScrolling.update(!settings.horizontalGestureDisableScrolling.lastValue)
            }
        )
    }
}