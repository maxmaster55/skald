/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.library.display.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.presentation.library.model.LibraryLayout
import com.skald.ui.common.components.settings.SliderWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.theme.ExpandingTransition

@Composable
fun LibraryGridSizeOption() {
    val settings = LocalSettings.current

    ExpandingTransition(visible = settings.libraryLayout.value == LibraryLayout.GRID) {
        SliderWithTitle(
            value = settings.libraryGridSize.value
                    to " ${stringResource(R.string.grid_size_per_row)}",
            valuePlaceholder = stringResource(id = R.string.grid_size_auto),
            showPlaceholder = settings.libraryAutoGridSize.value,
            fromValue = 0,
            toValue = 10,
            title = stringResource(id = R.string.grid_size_option),
            onValueChange = {
                settings.libraryAutoGridSize.update(it == 0)
                settings.libraryGridSize.update(it)
            }
        )
    }
}