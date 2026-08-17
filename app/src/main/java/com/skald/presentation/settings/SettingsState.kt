/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.settings

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Immutable
import com.skald.domain.model.library.Category
import com.skald.domain.model.reader.ColorPreset

@Immutable
data class SettingsState(
    val colorPresets: List<ColorPreset> = emptyList(),
    val selectedColorPreset: ColorPreset = ColorPreset.default,
    val animateColorPreset: Boolean = false,
    val colorPresetListState: LazyListState = LazyListState(),

    val categories: List<Category> = emptyList()
)