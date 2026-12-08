/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.placeholder

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.dp
import com.skald.ui.design.EmptyState

/**
 * Empty placeholder. It usually is placed when the list is empty.
 *
 * @param modifier Modifier to be applied.
 * @param message The message.
 * @param icon Optional icon; leave null when a bigger visual (the companion
 *             bot) is composed above the placeholder instead.
 * @param actionTitle Optional action.
 * @param action On click action.
 */
@Composable
fun EmptyPlaceholder(
    modifier: Modifier = Modifier,
    message: String,
    icon: Painter? = null,
    actionTitle: String? = null,
    action: () -> Unit = {}
) {
    EmptyState(
        message = message,
        modifier = modifier,
        actionTitle = actionTitle,
        onAction = action,
        mascot = icon?.let { painter ->
            {
                Icon(
                    painter = painter,
                    contentDescription = message,
                    modifier = Modifier.size(150.dp),
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
        }
    )
}
