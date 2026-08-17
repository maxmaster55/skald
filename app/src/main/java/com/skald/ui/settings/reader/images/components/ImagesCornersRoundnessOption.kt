/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.reader.images.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SliderWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.theme.ExpandingTransition

@Composable
fun ImagesCornersRoundnessOption() {
    val settings = LocalSettings.current

    ExpandingTransition(visible = settings.images.value) {
        SliderWithTitle(
            value = settings.imagesCornersRoundness.value to "pt",
            fromValue = 0,
            toValue = 24,
            title = stringResource(id = R.string.images_corners_roundness_option),
            onValueChange = {
                settings.imagesCornersRoundness.update(it)
            }
        )
    }
}