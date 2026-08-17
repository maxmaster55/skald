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
import com.skald.ui.common.components.settings.SliderWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.theme.ExpandingTransition

@Composable
fun ParagraphIndentationOption() {
    val settings = LocalSettings.current

    ExpandingTransition(
        visible = settings.textAlignment.value != ReaderTextAlignment.CENTER &&
                settings.textAlignment.value != ReaderTextAlignment.END
    ) {
        SliderWithTitle(
            value = settings.paragraphIndentation.value to "pt",
            fromValue = 0,
            toValue = 12,
            title = stringResource(id = R.string.paragraph_indentation_option),
            onValueChange = {
                settings.paragraphIndentation.update(it)
            }
        )
    }
}