/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.reader.progress.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SliderWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.theme.ExpandingTransition

@Composable
fun ProgressBarPaddingOption() {
    val settings = LocalSettings.current

    ExpandingTransition(visible = settings.progressBar.value) {
        SliderWithTitle(
            value = settings.progressBarPadding.value to "pt",
            fromValue = 1,
            toValue = 12,
            title = stringResource(id = R.string.progress_bar_padding_option),
            onValueChange = {
                settings.progressBarPadding.update(it)
            }
        )
    }
}