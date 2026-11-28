/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.decision

import com.skald.data.analysis.EmbeddingEngineProvider
import com.skald.data.analysis.HashingEmbeddingEngine
import com.skald.domain.analysis.Vectors
import com.skald.domain.decision.Decision
import com.skald.domain.decision.DecisionEngine
import com.skald.domain.decision.Decisions
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The no-LLM fast tier: picks the option whose embedding is closest to the
 * state's embedding.
 *
 * Honestly weaker than [LlmDecisionEngine]. This measures similarity, not
 * reasoning — fine for topical judgements like genre, poor for anything that
 * turns on negation, roles or logic. Probabilities are a sharpened softmax of
 * cosine scores, so treat confidence as rough.
 *
 * Unavailable when only the bag-of-words hashing fallback is active: hashed
 * words carry no meaning to compare, and its "decisions" would be noise.
 */
@Singleton
class EmbeddingDecisionEngine @Inject constructor(
    private val provider: EmbeddingEngineProvider
) : DecisionEngine {

    override val id: String = "embedding"

    override suspend fun isAvailable(): Boolean = semanticEngineOrNull()?.isReady() == true

    override suspend fun choose(
        state: String,
        question: String,
        options: List<String>
    ): Decision<String>? {
        if (options.isEmpty() || options.size > Decisions.MAX_OPTIONS) return null
        if (options.size == 1) return Decision(options, floatArrayOf(1f))
        val engine = semanticEngineOrNull() ?: return null
        return try {
            val query = engine.embedQuery(state)
            val sims = options.map { option ->
                Vectors.cosine(query, engine.embedDocument("$question: $option"))
            }.toFloatArray()
            Decisions.fromSimilarities(sims)?.let { Decision(options, it) }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            null
        }
    }

    private fun semanticEngineOrNull() =
        provider.engine().takeUnless { it is HashingEmbeddingEngine }
}
