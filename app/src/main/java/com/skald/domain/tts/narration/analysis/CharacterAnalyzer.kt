/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration.analysis

import com.skald.domain.tts.narration.Gender
import com.skald.domain.tts.narration.Utterance

/** How a character profile was arrived at. */
enum class AnalysisSource { HEURISTIC, MODEL }

/** What the analysis knows about one character. */
data class CharacterProfile(
    val name: String,
    val gender: Gender,
    val source: AnalysisSource
)

/**
 * Works out the cast of a book: who the characters are and what gender they are.
 *
 * Two implementations sit behind this, and the split is the whole point of the
 * interface. The heuristic one is instant and always available; the model one is
 * an optional, slower, more accurate pass over the same text. Playback starts on
 * the heuristic immediately, and the deep scan — when the user has enabled it and
 * the model is installed — refines the result in the background without the rest
 * of the pipeline knowing which produced it.
 */
interface CharacterAnalyzer {

    /** Whether this analyzer needs a downloaded model to run. */
    val requiresModel: Boolean

    /** True when [analyze] can be called (model present and loaded). */
    suspend fun isReady(): Boolean

    /**
     * Produce a profile per character found in [utterances]. Implementations may
     * report progress through [onProgress] as a 0..1 fraction, since the model
     * pass over a whole book is slow enough to warrant a progress indicator.
     */
    suspend fun analyze(
        utterances: List<Utterance>,
        onProgress: (Float) -> Unit = {}
    ): List<CharacterProfile>
}
