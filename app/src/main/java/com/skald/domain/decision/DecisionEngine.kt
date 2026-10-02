/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.decision

/**
 * Answers typed questions about some text without generating any.
 *
 * The "System One" half of the app's AI: fast, fixed-shape judgements (which
 * genre, is this a person, which gender) that used to be asked of the full
 * model as free text and then parsed. Free-form answers — the Ask screen —
 * still go to the generator; that is the "System Two" job.
 *
 * Every call may return null: no model, a native library too old to decide,
 * an over-long prompt. Callers must have a fallback, and all of them do.
 */
interface DecisionEngine {

    /** Short name for logs ("llm-logits", "embedding"). */
    val id: String

    suspend fun isAvailable(): Boolean

    /**
     * Pick one of [options] (at most [Decisions.MAX_OPTIONS]) for [question]
     * about [state]. Options are plain-language descriptions; the engine owns
     * the labelling.
     */
    suspend fun choose(state: String, question: String, options: List<String>): Decision<String>?

    /** P(statement is true about [state]), or null. */
    suspend fun probability(state: String, statement: String): Float? =
        choose(state, "Is this statement true? $statement", listOf("Yes", "No"))
            ?.probabilityOf("Yes")
}
