/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("FunctionName")

package com.skald.ui.start

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.engine.EyeStyle
import com.skald.R
import com.skald.ui.common.components.settings.ChipsWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.common.model.ListItem
import com.skald.ui.settings.components.SettingsSubcategoryTitle
import com.skald.ui.settings.appearance.theme_preferences.ThemePreferencesSubcategory

fun LazyListScope.StartSettingsLayoutAppearance() {
    ThemePreferencesSubcategory(
        title = { stringResource(id = R.string.start_theme_preferences) },
        titleColor = { MaterialTheme.colorScheme.secondary },
        showDivider = true
    )

    // First-start companion customization: body shape + eye style.
    item {
        Spacer(modifier = Modifier.height(16.dp))
        SettingsSubcategoryTitle(
            title = stringResource(id = R.string.mascot_settings),
            color = MaterialTheme.colorScheme.secondary
        )
        Spacer(modifier = Modifier.height(12.dp))
    }
    item {
        val settings = LocalSettings.current
        ChipsWithTitle(
            title = stringResource(id = R.string.mascot_shape_option),
            chips = listOf("BALL", "EGG", "HEXAGON", "PLAY", "BURST", "COMET").map { raw ->
                ListItem(
                    item = raw,
                    title = raw.lowercase().replaceFirstChar { c -> c.uppercase() },
                    selected = settings.mascotShape.value.equals(raw, ignoreCase = true)
                )
            },
            onClick = { settings.mascotShape.update(it) }
        )
    }
    item {
        val settings = LocalSettings.current
        ChipsWithTitle(
            title = stringResource(id = R.string.mascot_eye_style_option),
            chips = EyeStyle.entries.map { style ->
                ListItem(
                    item = style,
                    title = stringResource(
                        when (style) {
                            EyeStyle.CLASSIC -> R.string.mascot_eye_style_classic
                            EyeStyle.BIG -> R.string.mascot_eye_style_big
                            EyeStyle.ROUND -> R.string.mascot_eye_style_round
                            EyeStyle.DOT -> R.string.mascot_eye_style_dot
                            EyeStyle.VIZOR -> R.string.mascot_eye_style_vizor
                        }
                    ),
                    selected = style.name == settings.mascotEyeStyle.value
                )
            },
            onClick = { settings.mascotEyeStyle.update(it.name) }
        )
    }
}
