/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.models

import kotlinx.serialization.Serializable

/**
 * What a downloaded model is *for*.
 *
 * Without this every model added from the Hub landed in the deep-scan list,
 * including embedders — which then could not be selected where they were
 * actually needed and would have failed if they had been.
 */
@Serializable
enum class ModelKind { GENERATION, EMBEDDING }

/**
 * A GGUF model the deep scan can run, whether it shipped with the app or the
 * user added it from the Hub.
 *
 * The built-in [com.skald.data.tts.DeepScanModel] entries convert into this, so
 * everything downstream — path resolution, install checks, downloads — works on
 * one type and neither knows nor cares where a model came from.
 */
@Serializable
data class LlmModel(
    val id: String,
    val displayName: String,
    val fileName: String,
    val url: String,
    val bytes: Long,
    val description: String,
    /** False for the two models the app ships with; they cannot be removed. */
    val userAdded: Boolean = false,
    val kind: ModelKind = ModelKind.GENERATION
)
