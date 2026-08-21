/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.reader.progress.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings

@Composable
fun ReaderTopBarProgressOption() {
    val settings = LocalSettings.current

    SwitchWithTitle(
        selected = settings.readerTopBarProgress.value,
        title = stringResource(R.string.reader_top_bar_progress_option),
        description = stringResource(R.string.reader_top_bar_progress_option_desc),
        onClick = {
            settings.readerTopBarProgress.update(!settings.readerTopBarProgress.lastValue)
        }
    )
}
