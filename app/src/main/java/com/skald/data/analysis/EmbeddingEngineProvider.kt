/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis

import android.app.Application
import com.skald.domain.analysis.EmbeddingEngine
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hands out the best embedding engine currently available.
 *
 * Callers ask for "the engine" and index or search with whatever they get. The
 * only thing they must do is store [EmbeddingEngine.id] beside each vector,
 * which is what makes swapping the model safe: after a switch the old rows no
 * longer match the active id, the EMBEDDING stage sees a book with no vectors
 * for the current engine, and re-indexes it in the background.
 */
@Singleton
class EmbeddingEngineProvider @Inject constructor(
    private val application: Application,
    private val hashing: HashingEmbeddingEngine
) {

    val modelFile: File
        get() = File(File(application.filesDir, "models"), MediaPipeEmbeddingEngine.MODEL_FILE)

    fun isSemanticModelInstalled(): Boolean = modelFile.exists()

    @Volatile
    private var semantic: MediaPipeEmbeddingEngine? = null

    /**
     * The active engine. Re-checked each call rather than cached at startup, so
     * finishing the download switches the pipeline over without a restart.
     */
    fun engine(): EmbeddingEngine {
        if (!isSemanticModelInstalled()) {
            semantic?.close()
            semantic = null
            return hashing
        }
        return semantic ?: MediaPipeEmbeddingEngine(application, modelFile).also { semantic = it }
    }

    /** Frees the model's native memory; the next [engine] call reloads it. */
    fun release() {
        semantic?.close()
        semantic = null
    }
}
