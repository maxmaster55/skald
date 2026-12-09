/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.skald.ui.common.components.settings_row.RowPosition
import com.skald.ui.common.components.settings_row.RowTrailing
import com.skald.ui.common.components.settings_row.SettingsRow
import com.skald.ui.common.helpers.LocalSettings

/**
 * A toggle setting, drawn as the shared Setting Row so every settings page
 * reads the same. [horizontalPadding] and [verticalPadding] place the row card.
 */
@Composable
fun SwitchWithTitle(
    modifier: Modifier = Modifier,
    selected: Boolean,
    title: String,
    description: String? = null,
    horizontalPadding: Dp = 18.dp,
    verticalPadding: Dp = 8.dp,
    onClick: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val hapticsEnabled = LocalSettings.current.hapticFeedback.value
    SettingsRow(
        title = title,
        subtitle = description?.takeIf { it.isNotBlank() },
        position = RowPosition.Only,
        trailing = RowTrailing.Toggle(selected),
        modifier = modifier.padding(horizontal = horizontalPadding, vertical = verticalPadding / 2),
        onClick = {
            if (hapticsEnabled) haptics.performHapticFeedback(HapticFeedbackType.ToggleOn)
            onClick()
        }
    )
}
