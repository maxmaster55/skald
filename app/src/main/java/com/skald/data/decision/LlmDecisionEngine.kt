/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.decision

import com.skald.core.log.logD
import com.skald.data.llm.OnDeviceLlm
import com.skald.domain.decision.Decision
import com.skald.domain.decision.DecisionEngine
import com.skald.domain.decision.Decisions
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "LlmDecision"

/**
 * Decisions from the on-device language model's next-token letter scores: one
 * forward pass, no generated text, nothing to parse.
 *
 * Needs a GGUF model and a native library that has `nativeDecide`; otherwise
 * [isAvailable] is false or [choose] returns null and callers fall back.
 */
@Singleton
class LlmDecisionEngine @Inject constructor(
    private val llm: OnDeviceLlm
) : DecisionEngine {

    override val id: String = "llm-logits"

    override suspend fun isAvailable(): Boolean = llm.isDecisionModelAvailable()

    override suspend fun choose(
        state: String,
        question: String,
        options: List<String>
    ): Decision<String>? {
        if (options.isEmpty()) return null
        if (options.size == 1) return Decision(options, floatArrayOf(1f))
        val startedAt = System.currentTimeMillis()
        val result = if (options.size <= Decisions.MAX_OPTIONS) {
            decideGroup(state, question, options)?.let { Decision(options, it) }
        } else {
            knockout(state, question, options)
        }
        logD(TAG, "choose(${options.size} options) took ${System.currentTimeMillis() - startedAt}ms")
        return result
    }

    /** Probabilities for one prompt of at most [Decisions.MAX_OPTIONS] options. */
    private suspend fun decideGroup(
        state: String,
        question: String,
        options: List<String>
    ): FloatArray? {
        val prompt = Decisions.chatMl(SYSTEM, Decisions.choicePrompt(state, question, options))
        val logits = llm.decide(prompt, Decisions.labels(options.size).toTypedArray()).getOrNull()
        return Decisions.decide(options, logits)?.probabilities
    }

    /**
     * Too many options for one prompt: split into groups of at most
     * [Decisions.MAX_OPTIONS], decide each, keep each group's top
     * `MAX_OPTIONS / groups` options, and decide among those finalists in a
     * final round. Eliminated options get probability 0; finalists get their
     * final-round probability. Any failed round makes the whole result null.
     */
    private suspend fun knockout(
        state: String,
        question: String,
        options: List<String>
    ): Decision<String>? {
        val groups = options.indices.chunked(Decisions.MAX_OPTIONS)
        val perGroup = (Decisions.MAX_OPTIONS / groups.size).coerceAtLeast(1)
        if (groups.size > Decisions.MAX_OPTIONS) return null // finalists would not fit one round
        val finalists = mutableListOf<Int>()
        for (group in groups) {
            val p = decideGroup(state, question, group.map { options[it] }) ?: return null
            finalists += group.indices.sortedByDescending { p[it] }.take(perGroup).map { group[it] }
        }
        val finalP = decideGroup(state, question, finalists.map { options[it] }) ?: return null
        val all = FloatArray(options.size)
        finalists.forEachIndexed { i, original -> all[original] = finalP[i] }
        return Decision(options, all)
    }

    private companion object {
        const val SYSTEM = "You are a careful assistant that answers multiple-choice questions about " +
            "passages from books. Reply with a single option letter."
    }
}
