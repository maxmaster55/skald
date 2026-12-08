/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis

import android.content.Context
import com.skald.domain.analysis.EmbeddingEngine
import java.io.File

/**
 * fdroid flavor: MediaPipe is not linked. MEDIAPIPE models are hidden from
 * the picker, so this is never selected; if reached it fails cleanly.
 */
class MediaPipeEmbeddingEngine(
    @Suppress("unused") private val context: Context,
    @Suppress("unused") private val modelFile: File,
    override val id: String,
    override val dimension: Int,
    @Suppress("unused") private val reports: com.skald.data.compute.ComputeReports? = null,
    @Suppress("unused") private val allowGpu: Boolean = true
) : EmbeddingEngine {

    override val requiresModel: Boolean = true

    override suspend fun isReady(): Boolean = false

    override suspend fun embed(text: String): FloatArray? =
        throw UnsupportedOperationException("MediaPipe is not part of this build")

    companion object {
        const val MODEL_FILE = "universal_sentence_encoder.tflite"
        const val MODEL_URL =
            "https://storage.googleapis.com/mediapipe-models/text_embedder/" +
                "universal_sentence_encoder/float32/latest/universal_sentence_encoder.tflite"
        const val MODEL_BYTES = 6_300_000L
    }
}
