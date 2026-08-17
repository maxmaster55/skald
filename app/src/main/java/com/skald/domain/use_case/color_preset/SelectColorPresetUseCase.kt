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

private const val TAG = "SelectColorPreset"

class SelectColorPresetUseCase @Inject constructor(
    private val colorPresetRepository: ColorPresetRepository
) {

    suspend operator fun invoke(colorPreset: ColorPreset) {
        logI(TAG, "Selecting [${colorPreset.id}] color preset.")

        colorPresetRepository.selectColorPreset(colorPreset).fold(
            onSuccess = {
                logI(TAG, "Successfully selected [${colorPreset.id}] color preset.")
            },
            onFailure = {
                logE(
                    TAG,
                    "Could not select [${colorPreset.id}] color preset with error: ${it.message}"
                )
            }
        )
    }
}