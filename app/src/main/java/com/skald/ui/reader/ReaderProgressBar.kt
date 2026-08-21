/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.theme.model.HorizontalAlignment

@Composable
fun ReaderProgressBar(
    progress: String,
    progressBarPadding: Dp,
    pillStyle: Boolean,
    progressBarAlignment: HorizontalAlignment,
    progressBarFontSize: TextUnit,
    fontColor: Color,
    sidePadding: Dp
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(
                horizontal = sidePadding,
                vertical = progressBarPadding
            ),
        contentAlignment = progressBarAlignment.alignment
    ) {
        DisableSelection {
            Surface(
                color = if (pillStyle) MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f) else Color.Transparent,
                contentColor = fontColor,
                shape = RoundedCornerShape(if (pillStyle) 50 else 0)
            ) {
                StyledText(
                    text = progress,
                    modifier = Modifier.padding(horizontal = if (pillStyle) 10.dp else 0.dp, vertical = if (pillStyle) 4.dp else 0.dp),
                    style = LocalTextStyle.current.copy(
                        color = fontColor,
                        fontSize = progressBarFontSize
                    ),
                    maxLines = 1
                )
            }
        }
    }
}