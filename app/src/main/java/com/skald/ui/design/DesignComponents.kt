/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.theme.SkaldTokens

/**
 * Folio core components. Screens agent: reuse these; do not invent a second theme.
 *
 * Motion: grow/fade in place. Open [SkaldTokens.openMs] (~400), close
 * [SkaldTokens.closeMs] (~200). Never slide in from off-screen.
 */

@Composable
fun SettingsSectionHeader(title: String, modifier: Modifier = Modifier) {
    StyledText(
        text = title,
        modifier = modifier.padding(top = SkaldTokens.space6, bottom = SkaldTokens.space2),
        style = MaterialTheme.typography.titleSmall.copy(
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    )
}

@Composable
fun EmptyState(
    message: String,
    modifier: Modifier = Modifier,
    actionTitle: String? = null,
    onAction: () -> Unit = {},
    mascot: @Composable (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SkaldTokens.space8, vertical = SkaldTokens.space6),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        mascot?.invoke()
        if (mascot != null) Spacer(Modifier.height(SkaldTokens.space3))
        StyledText(
            text = message,
            style = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        )
        if (actionTitle != null) {
            Spacer(Modifier.height(SkaldTokens.space3))
            TextButton(onClick = onAction) {
                Text(actionTitle, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
fun ErrorState(
    message: String,
    modifier: Modifier = Modifier,
    retryTitle: String = "Retry",
    onRetry: () -> Unit = {},
) {
    EmptyState(
        message = message,
        modifier = modifier,
        actionTitle = retryTitle,
        onAction = onRetry
    )
}

@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 16.dp,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                RoundedCornerShape(SkaldTokens.controlRadius)
            )
    )
}

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search",
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(placeholder) },
        singleLine = true,
        shape = MaterialTheme.shapes.small
    )
}

@Composable
fun DownloadProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier,
) {
    if (progress == null) {
        LinearProgressIndicator(modifier = modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = modifier.fillMaxWidth()
        )
    }
}
