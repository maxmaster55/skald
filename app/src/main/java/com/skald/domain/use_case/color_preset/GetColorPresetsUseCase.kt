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

private const val TAG = "GetColorPresets"

class GetColorPresetsUseCase @Inject constructor(
    private val colorPresetRepository: ColorPresetRepository
) {

    suspend operator fun invoke(): List<ColorPreset> {
        logI(TAG, "Getting color presets.")

        return colorPresetRepository.getColorPresets().fold(
            onSuccess = {
                logI(TAG, "Successfully got [${it.size}] color presets.")
                it
            },
            onFailure = {
                logE(TAG, "Could not get color presets with error: ${it.message}")
                emptyList()
            }
        )
    }
}