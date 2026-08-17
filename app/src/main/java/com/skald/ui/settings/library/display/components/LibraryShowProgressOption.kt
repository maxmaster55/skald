/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.library.display.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings

@Composable
fun LibraryShowProgressOption() {
    val settings = LocalSettings.current

    SwitchWithTitle(
        selected = settings.libraryShowProgress.value,
        title = stringResource(id = R.string.show_progress_option),
        onClick = {
            settings.libraryShowProgress.update(!settings.libraryShowProgress.lastValue)
        }
    )
}