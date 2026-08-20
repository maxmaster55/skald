/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.model.reader

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class ColorPreset(
    val id: Int,
    val name: String,
    val backgroundColor: Color,
    val fontColor: Color,
    val isSelected: Boolean
) {
    companion object {
        val default = ColorPreset(
            id = -1,
            name = "",
            backgroundColor = Color(0xFFFAF8FF), // Blue Light Surface (hardcoded)
            fontColor = Color(0xFF44464F), // Blue Light OnSurfaceVariant (hardcoded)
            isSelected = false
        )

        /**
         * Dedicated dark preset used when the reader color preset is left on
         * "auto" and the phone/app is in dark mode. Readable light text on a
         * near-black background, in the spirit of the app's Material You dark
         * surfaces (see ui/theme color themes dark schemes).
         */
        val autoDark = ColorPreset(
            id = -2,
            name = "",
            backgroundColor = Color(0xFF141218), // Material dark Surface (hardcoded)
            fontColor = Color(0xFFCAC4D0), // Material dark OnSurfaceVariant (hardcoded)
            isSelected = false
        )
    }
}