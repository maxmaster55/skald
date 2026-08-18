/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis

import android.content.Context
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder
import com.skald.core.log.logE
import com.skald.domain.analysis.EmbeddingEngine
import com.skald.domain.analysis.Vectors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The real semantic engine: a sentence encoder running on-device through
 * MediaPipe — the same runtime the deep character scan already uses, so it adds
 * a task library rather than a second inference stack.
 *
 * The model is a separate ~6 MB download because bundling it would grow the APK
 * for every user including the ones who never search. Until it is downloaded,
 * [EmbeddingEngineProvider] hands out [HashingEmbeddingEngine] instead and the
 * app works, just with lexical rather than semantic matching.
 */
class MediaPipeEmbeddingEngine(
    private val context: Context,
    private val modelFile: File
) : EmbeddingEngine {

    override val id: String = "use-lite-v1"

    /** Universal Sentence Encoder Lite's output width. */
    override val dimension: Int = 100

    override val requiresModel: Boolean = true

    @Volatile
    private var embedder: TextEmbedder? = null

    override suspend fun isReady(): Boolean = modelFile.exists()

    private suspend fun ensureLoaded(): TextEmbedder = withContext(Dispatchers.IO) {
        embedder ?: TextEmbedder.createFromOptions(
            context,
            TextEmbedder.TextEmbedderOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(modelFile.absolutePath).build())
                // Normalising in the model means the stored vectors are unit
                // length, and similarity is then a plain dot product.
                .setL2Normalize(true)
                .setQuantize(false)
                .build()
        ).also { embedder = it }
    }

    override suspend fun embed(text: String): FloatArray = withContext(Dispatchers.Default) {
        runCatching {
            val result = ensureLoaded().embed(text)
            val floats = result.embeddingResult().embeddings().firstOrNull()?.floatEmbedding()
                ?: return@runCatching FloatArray(dimension)
            Vectors.normalise(floats.copyOf())
        }.getOrElse {
            logE(TAG, "Embedding failed, returning a zero vector: ${it.message}")
            FloatArray(dimension)
        }
    }

    override fun close() {
        runCatching { embedder?.close() }
        embedder = null
    }

    companion object {
        private const val TAG = "MediaPipeEmbedding"

        /** Filename under the app's `models` directory once downloaded. */
        const val MODEL_FILE = "universal_sentence_encoder.tflite"

        const val MODEL_URL =
            "https://storage.googleapis.com/mediapipe-models/text_embedder/" +
                "universal_sentence_encoder/float32/latest/universal_sentence_encoder.tflite"

        /** Roughly 6 MB — small enough to offer over mobile data without a warning. */
        const val MODEL_BYTES = 6_300_000L
    }
}
