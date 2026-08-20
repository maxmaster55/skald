/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.models

/**
 * How well a model is expected to run on this device.
 *
 * Based on device capabilities (available RAM, storage) and model characteristics
 * (file size, typical memory requirements).
 */
enum class RecommendationTier(val order: Int) {
    /** Verified to work well on this device. */
    RECOMMENDED(0),
    /** Likely to work, but performance untested. */
    COMPATIBLE(1),
    /** May run slowly on this device's hardware. */
    SLOW(2),
    /** Does not fit in available storage. */
    TOO_LARGE(3);

    val isViable: Boolean get() = this != TOO_LARGE
}
