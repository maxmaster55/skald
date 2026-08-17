/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.reader.text.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.presentation.reader.model.ReaderTextAlignment
import com.skald.ui.common.components.settings.SegmentedButtonWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.common.model.ListItem

@Composable
fun TextAlignmentOption() {
    val settings = LocalSettings.current

    SegmentedButtonWithTitle(
        title = stringResource(id = R.string.text_alignment_option),
        buttons = ReaderTextAlignment.entries.map { item ->
            ListItem(
                item = item,
                title = stringResource(id = item.title),
                selected = item == settings.textAlignment.value
            )
        },
        onClick = { item ->
            settings.textAlignment.update(item)
        }
    )
}