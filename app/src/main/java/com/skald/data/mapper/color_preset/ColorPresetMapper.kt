/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.mapper.color_preset

import com.skald.data.local.dto.ColorPresetEntity
import com.skald.domain.model.reader.ColorPreset

interface ColorPresetMapper {
    fun toColorPresetEntity(colorPreset: ColorPreset, order: Int): ColorPresetEntity
    fun toColorPreset(colorPresetEntity: ColorPresetEntity): ColorPreset
}