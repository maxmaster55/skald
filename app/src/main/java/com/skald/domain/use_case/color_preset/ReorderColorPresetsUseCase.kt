/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.color_preset

import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.domain.model.reader.ColorPreset
import com.skald.domain.repository.ColorPresetRepository
import javax.inject.Inject

private const val TAG = "ReorderPresets"

class ReorderColorPresetsUseCase @Inject constructor(
    private val colorPresetRepository: ColorPresetRepository
) {

    suspend operator fun invoke(colorPresets: List<ColorPreset>) {
        logI(TAG, "Reordering [${colorPresets.size}] color presets.")

        colorPresetRepository.reorderColorPresets(colorPresets).fold(
            onSuccess = {
                logI(TAG, "Successfully reordered [${colorPresets.size}] color presets.")
            },
            onFailure = {
                logE(
                    TAG,
                    "Could not reorder [${colorPresets.size}] color presets with error: ${it.message}"
                )
            }
        )
    }
}