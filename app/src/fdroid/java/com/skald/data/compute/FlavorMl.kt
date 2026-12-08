/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.compute

/** The fdroid flavor links no TFLite, so there is no TFLite GPU delegate. */
internal object FlavorMl {
    fun tfliteGpuAvailable(): Boolean = false
}
