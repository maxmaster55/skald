/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.theme.SkaldTokens

/** Section label shared by the settings sub-screens. */
@Composable
fun SettingsSectionHeader(text: String) {
    StyledText(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = SkaldTokens.space5,
                end = SkaldTokens.space5,
                top = SkaldTokens.space4,
                bottom = SkaldTokens.space2
            ),
        style = MaterialTheme.typography.titleSmall
            .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    )
}
