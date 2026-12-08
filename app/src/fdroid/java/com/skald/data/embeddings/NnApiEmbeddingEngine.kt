/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.embeddings

import android.content.Context
import com.skald.domain.analysis.EmbeddingEngine
import java.io.File

/**
 * fdroid flavor: TFLite is not linked. TFLITE models are hidden from the
 * picker (see EmbeddingEngineProvider.choices), so this is never selected;
 * if it is reached anyway it fails and search falls back to the built-in
 * embedder.
 */
class NnApiEmbeddingEngine(
    @Suppress("unused") private val context: Context,
    @Suppress("unused") private val modelFile: File,
    override val id: String = "minilm-l6-v2-tflite-nnapi",
    override val dimension: Int = 384,
    @Suppress("unused") private val reports: com.skald.data.compute.ComputeReports? = null
) : EmbeddingEngine {

    override val requiresModel: Boolean = true

    override suspend fun isReady(): Boolean = false

    override suspend fun embed(text: String): FloatArray? =
        throw UnsupportedOperationException("TFLite is not part of this build")

    companion object {
        const val MODEL_FILE = "sentence_transformer.tflite"
        const val MODEL_URL =
            "https://huggingface.co/Madhur-Prakash-Mangal/all-MiniLM-L6-v2-tflite/resolve/main/sentence_transformer.tflite"
        const val MODEL_BYTES = 22_793_792L
    }
}
