/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.settings

import androidx.compose.runtime.Immutable
import com.skald.domain.model.reader.ColorPreset

@Immutable
sealed class SettingsEffect {
    data class OnSwitchedColorPreset(
        val newColorPreset: ColorPreset
    ) : SettingsEffect()
}