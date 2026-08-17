/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.reader.font.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.ChipsWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.common.model.ListItem
import com.skald.ui.reader.data.ReaderData

@Composable
fun FontFamilyOption() {
    val settings = LocalSettings.current

    ChipsWithTitle(
        title = stringResource(id = R.string.font_family_option),
        chips = ReaderData.fonts.map { item ->
            ListItem(
                item = item,
                title = item.fontName.asString(),
                textStyle = {
                    MaterialTheme.typography.labelLarge.copy(
                        fontFamily = item.font
                    )
                },
                selected = item == settings.fontFamily.value
            )
        },
        onClick = { item ->
            settings.fontFamily.update(item)
        }
    )
}