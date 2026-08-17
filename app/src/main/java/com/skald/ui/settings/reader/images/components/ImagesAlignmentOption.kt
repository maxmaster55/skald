/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.reader.images.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SegmentedButtonWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.common.model.ListItem
import com.skald.ui.theme.ExpandingTransition
import com.skald.ui.theme.model.HorizontalAlignment

@Composable
fun ImagesAlignmentOption() {
    val settings = LocalSettings.current

    ExpandingTransition(visible = settings.images.value) {
        SegmentedButtonWithTitle(
            title = stringResource(id = R.string.images_alignment_option),
            buttons = HorizontalAlignment.entries.map { item ->
                ListItem(
                    item = item,
                    title = stringResource(id = item.title),
                    selected = item == settings.imagesAlignment.value
                )
            },
            onClick = { item ->
                settings.imagesAlignment.update(item)
            }
        )
    }
}