/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.appearance.colors.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SliderWithTitle
import com.skald.ui.common.helpers.LocalSettings

/**
 * How strong the read-aloud overlay is.
 *
 * The overlay is painted in the active font colour at this opacity, so it follows
 * the colour preset automatically; here the user only decides how strongly it
 * tints the text it is sitting on.
 */
@Composable
fun HighlightedReadingAlphaOption() {
    val settings = LocalSettings.current

    SliderWithTitle(
        value = settings.highlightedReadingAlpha.value to "%",
        title = stringResource(id = R.string.highlighted_reading_alpha_option),
        toValue = 100,
        onValueChange = {
            settings.highlightedReadingAlpha.update(it)
        }
    )
}