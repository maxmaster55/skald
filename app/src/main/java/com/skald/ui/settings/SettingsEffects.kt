/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.SharedFlow
import com.skald.R
import com.skald.presentation.settings.SettingsEffect
import com.skald.ui.common.helpers.showToast

@Composable
fun SettingsEffects(effects: SharedFlow<SettingsEffect>) {
    val context = LocalContext.current

    LaunchedEffect(effects) {
        effects.collect { effect ->
            when (effect) {
                is SettingsEffect.OnSwitchedColorPreset -> {
                    context.getString(
                        R.string.color_preset_selected_query,
                        effect.newColorPreset.name.ifBlank {
                            context.getString(
                                R.string.color_preset_query,
                                effect.newColorPreset.id.toString()
                            )
                        }.trim()
                    ).showToast(context, longToast = false)
                }
            }
        }
    }
}