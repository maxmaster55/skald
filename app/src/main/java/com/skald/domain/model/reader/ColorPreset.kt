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
            backgroundColor = Color(0xFFF4F1EA), // Folio paper (reader only)
            fontColor = Color(0xFF2A2724),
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
            backgroundColor = Color(0xFF0E1114), // Folio night
            fontColor = Color(0xFFC8C4BC),
            isSelected = false
        )
    }
}