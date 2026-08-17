/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("FunctionName")

package com.skald.ui.settings.reader.text

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.settings.components.SettingsSubcategory
import com.skald.ui.settings.reader.text.components.LineHeightOption
import com.skald.ui.settings.reader.text.components.ParagraphHeightOption
import com.skald.ui.settings.reader.text.components.ParagraphIndentationOption
import com.skald.ui.settings.reader.text.components.TextAlignmentOption

fun LazyListScope.TextSubcategory(
    titleColor: @Composable () -> Color = { MaterialTheme.colorScheme.primary },
    title: @Composable () -> String = { stringResource(id = R.string.text_reader_settings) },
    showTitle: Boolean = true,
    showDivider: Boolean = true
) {
    SettingsSubcategory(
        titleColor = titleColor,
        title = title,
        showTitle = showTitle,
        showDivider = showDivider
    ) {
        item {
            TextAlignmentOption()
        }

        item {
            LineHeightOption()
        }

        item {
            ParagraphHeightOption()
        }

        item {
            ParagraphIndentationOption()
        }
    }
}