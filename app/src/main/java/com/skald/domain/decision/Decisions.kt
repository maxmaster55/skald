/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.decision

import kotlin.math.exp
import kotlin.math.ln

/**
 * A typed answer to a choice question, with a probability per option.
 *
 * This is the "System One" shape popularised by TypeSafe's Jev: the model does
 * not write an answer, it is asked which of a fixed set of options is right and
 * every option gets a probability. There is no text to parse, so the answer can
 * never be malformed — only more or less confident.
 *
 * [probabilities] is aligned with [options] and sums to 1.
 */
data class Decision<T>(
    val options: List<T>,
    val probabilities: FloatArray
) {
    init {
        require(options.size == probabilities.size) { "one probability per option" }
        require(options.isNotEmpty()) { "a decision needs options" }
    }

    val bestIndex: Int get() = probabilities.indices.maxBy { probabilities[it] }

    val best: T get() = options[bestIndex]

    /** Probability of [best]. */
    val confidence: Float get() = probabilities[bestIndex]

    fun probabilityOf(option: T): Float {
        val i = options.indexOf(option)
        return if (i < 0) 0f else probabilities[i]
    }

    /** Options with their probabilities, most likely first. */
    fun ranked(): List<Pair<T, Float>> =
        options.indices.sortedByDescending { probabilities[it] }.map { options[it] to probabilities[it] }

    override fun equals(other: Any?): Boolean =
        other is Decision<*> && options == other.options && probabilities.contentEquals(other.probabilities)

    override fun hashCode(): Int = 31 * options.hashCode() + probabilities.contentHashCode()
}

/**
 * The maths and prompt shape shared by every decision backend.
 *
 * Kept free of Android and llama.cpp so it is unit-testable on the JVM.
 */
object Decisions {

    /**
     * Option labels, in order. Single capital letters are one token in every
     * tokenizer the app ships (Qwen, Llama, Gemma), which is what lets one
     * forward pass score them all. Sixteen is the cap the open Jev
     * re-implementations (JevK5 / SemIf) settle on; beyond that a small model's
     * letter preferences get noisy.
     */
    const val MAX_OPTIONS = 16
    private const val LETTERS = "ABCDEFGHIJKLMNOP"

    /**
     * Softmax temperature applied to raw letter logits. Values above 1 soften
     * the distribution: small instruct models are over-confident on their
     * first-token choice, and JevK5 fits ~1.05–1.2 on held-out data for models
     * in this size class. Not fitted for Skald's models — a conservative pick.
     */
    const val DEFAULT_TEMPERATURE = 1.2f

    fun labels(count: Int): List<String> {
        require(count in 1..MAX_OPTIONS) { "1..$MAX_OPTIONS options, got $count" }
        return LETTERS.take(count).map { it.toString() }
    }

    /**
     * Turns per-label log-scores into probabilities. Non-finite scores (a
     * label the tokenizer could not spell) get zero probability; if nothing is
     * finite the result is null rather than a made-up uniform answer.
     */
    fun probabilities(logits: FloatArray, temperature: Float = DEFAULT_TEMPERATURE): FloatArray? {
        if (logits.isEmpty()) return null
        val t = if (temperature > 0f) temperature else 1f
        val finite = logits.filter { it.isFinite() }
        if (finite.isEmpty()) return null
        val max = finite.max()
        val weights = DoubleArray(logits.size) { i ->
            val l = logits[i]
            if (l.isFinite()) exp(((l - max) / t).toDouble()) else 0.0
        }
        val sum = weights.sum()
        if (sum <= 0.0 || !sum.isFinite()) return null
        return FloatArray(logits.size) { (weights[it] / sum).toFloat() }
    }

    /** Builds a [Decision] from raw label log-scores, or null if unusable. */
    fun <T> decide(
        options: List<T>,
        logits: FloatArray?,
        temperature: Float = DEFAULT_TEMPERATURE
    ): Decision<T>? {
        if (logits == null || logits.size != options.size) return null
        val p = probabilities(logits, temperature) ?: return null
        return Decision(options, p)
    }

    /**
     * Scores between similarity values (e.g. cosine in [-1, 1]) are tiny, so a
     * plain softmax over them is near-uniform. This sharpens them first. Used
     * by the embedding backend, where there are no logits to read.
     */
    fun fromSimilarities(similarities: FloatArray, sharpness: Float = 20f): FloatArray? =
        probabilities(FloatArray(similarities.size) { similarities[it] * sharpness }, temperature = 1f)

    /** Shannon entropy in nats — handy for logging how torn a decision was. */
    fun entropy(p: FloatArray): Float =
        -p.sumOf { if (it > 0f) (it * ln(it.toDouble())) else 0.0 }.toFloat()

    /**
     * The user turn for a choice question, in a fixed shape: the state, the
     * question, then labelled options and an instruction to answer with the
     * letter alone. The caller wraps it in its model's chat template and the
     * prompt must end exactly where the answer starts (after the assistant
     * header), so the next token IS the decision.
     */
    fun choicePrompt(state: String, question: String, options: List<String>): String {
        val labels = labels(options.size)
        return buildString {
            append(state.trim())
            append("\n\nQuestion: ")
            append(question.trim())
            append('\n')
            options.forEachIndexed { i, option ->
                append(labels[i]).append(". ").append(option.trim()).append('\n')
            }
            append("Answer with the letter of the correct option only.")
        }
    }

    /** Qwen ChatML, ending at the start of the assistant's answer. */
    fun chatMl(system: String, user: String): String =
        "<|im_start|>system\n$system<|im_end|>\n" +
            "<|im_start|>user\n$user<|im_end|>\n" +
            "<|im_start|>assistant\n"
}
