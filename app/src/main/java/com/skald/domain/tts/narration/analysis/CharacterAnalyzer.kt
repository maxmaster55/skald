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
    val source: AnalysisSource,
    /**
     * False only when a model explicitly judged the name not to be a person.
     * Verification reports rejections as well as confirmations so the caller
     * can tell "rejected" apart from "not answered" — the second must keep the
     * heuristic's character, the first drops it.
     */
    val isCharacter: Boolean = true
)

/**
 * A name the heuristic proposed, with the evidence behind it.
 *
 * [sample] is one line the name is credited with speaking. A model judging
 * whether "Gu Master" is a person does far better with a sentence in front of it
 * than with the bare string.
 */
data class CharacterCandidate(
    val name: String,
    val linesSpoken: Int,
    val sample: String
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
        onProgress: suspend (Float) -> Unit = {}
    ): List<CharacterProfile>

    /**
     * Confirm which of [candidates] are real people, and give their gender.
     *
     * This is the cheap path and the one the pipeline uses. [analyze] reads the
     * whole book, which on a million-word novel is thousands of prompts and
     * hours of inference for a result the heuristic already has to 76 names.
     * Verifying that shortlist instead is a handful of prompts, because the
     * expensive half of the work — finding candidates in a million sentences —
     * is pattern matching, and only the judgement call needs a model.
     *
     * Returns null when the analyzer has nothing to add to the caller's own
     * list, which is the honest answer for the heuristic verifying itself.
     */
    suspend fun verify(
        candidates: List<CharacterCandidate>,
        onProgress: suspend (Float) -> Unit = {}
    ): List<CharacterProfile>? = null

    /**
     * Release any native resources (e.g. a loaded model). Default no-op; the
     * model-backed analyzers override it. Called by the analysis service once a
     * scan finishes or is cancelled, not by the analyzer itself.
     */
    fun close() {}
}
