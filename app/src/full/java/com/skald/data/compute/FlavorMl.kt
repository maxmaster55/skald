/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.compute

/** Capabilities of the prebuilt ML runtimes this flavor links. */
internal object FlavorMl {
    fun tfliteGpuAvailable(): Boolean = runCatching {
        org.tensorflow.lite.gpu.CompatibilityList().isDelegateSupportedOnThisDevice
    }.getOrDefault(false)
}
