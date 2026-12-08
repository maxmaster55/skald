/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import com.skald.domain.tts.TtsEngine

/**
 * fdroid flavor: sherpa-onnx is not linked, so no subclass exists and nothing
 * is ever an instance of this. It keeps the shared tuning code, which checks
 * `engine as? SherpaTtsEngine`, compiling unchanged.
 */
abstract class SherpaTtsEngine : TtsEngine() {

    @Volatile
    var threadCount: Int = AUTO_THREADS

    @Volatile
    var provider: String = PROVIDER_CPU

    @Volatile
    var activeProvider: String? = null
        private set

    companion object {
        const val PROVIDER_CPU = "cpu"
        const val PROVIDER_NNAPI = "nnapi"
        const val PROVIDER_XNNPACK = "xnnpack"
        const val AUTO_THREADS = 0
    }
}
