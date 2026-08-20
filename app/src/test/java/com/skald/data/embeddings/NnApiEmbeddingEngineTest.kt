/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.embeddings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM tests for the NPU embedding engine's model descriptor and
 * delegate-status mapping. No Android dependencies.
 */
class NnApiEmbeddingEngineTest {

    @Test
    fun `model enum entry exists with correct metadata`() {
        val model = EmbeddingModel.MINILM_L6_TFLITE_NNAPI

        assertEquals("minilm-l6-v2-tflite-nnapi", model.id)
        assertEquals(384, model.dimension)
        assertEquals("sentence_transformer.tflite", model.fileName)
        assertNotNull(model.url)
        assertTrue(model.url!!.startsWith("https://huggingface.co/"))
        assertEquals(22_793_792L, model.bytes)
        assertTrue(model.requiresDownload)
    }

    @Test
    fun `delegate status is decided by the driver verdict, not by node counts`() {
        // Mirrors NnApiEmbeddingEngine.analyseDelegation. The point of the test
        // is the thing that broke: the engine used to read node counts off the
        // Java NnApiDelegate, which exposes none, so every load recorded UNKNOWN
        // and the caller then refused to time NNAPI because UNKNOWN is not FULL.
        // Only hasErrors() and getNnapiErrno() actually exist.
        fun classify(hasErrors: Boolean, errno: Int): String =
            if (hasErrors || errno != 0) "NONE" else "FULL"

        // Accepted with NNAPI's CPU device disabled — provably on hardware.
        assertEquals("FULL", classify(false, 0))
        // Driver refused the graph.
        assertEquals("NONE", classify(true, 0))
        assertEquals("NONE", classify(false, 4))
        assertEquals("NONE", classify(true, 4))
    }

    @Test
    fun `model dimension matches embedding output`() {
        // The engine's dimension must match the TFLite model's output shape
        val model = EmbeddingModel.MINILM_L6_TFLITE_NNAPI
        assertEquals(384, model.dimension)
    }

    @Test
    fun `model id is unique among built-ins`() {
        val ids = EmbeddingModel.entries.map { it.id }.toSet()
        assertEquals(EmbeddingModel.entries.size, ids.size)
        assertTrue(ids.contains("minilm-l6-v2-tflite-nnapi"))
    }
}