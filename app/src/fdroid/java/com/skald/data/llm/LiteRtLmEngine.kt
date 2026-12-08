/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.llm

import com.skald.data.compute.Backend
import java.io.File

/**
 * fdroid flavor: LiteRT-LM is not linked. `.task`/`.litertlm` bundles report
 * unsupported, and generation runs on llama.cpp (built from source).
 */
class LiteRtLmEngine(@Suppress("unused") private val cacheDir: File) {

    val supported: Boolean get() = false

    suspend fun generate(modelFile: File, prompt: String): Result<String> =
        Result.failure(UnsupportedOperationException(UNSUPPORTED))

    suspend fun probe(modelFile: File): Map<Backend, Result<Double>> = mapOf(
        Backend.GPU to Result.failure(UnsupportedOperationException(UNSUPPORTED)),
        Backend.CPU to Result.failure(UnsupportedOperationException(UNSUPPORTED))
    )

    /** Nothing is ever resident in this flavor. */
    fun release() = Unit

    private companion object {
        const val UNSUPPORTED = "LiteRT-LM is not part of this build"
    }
}
