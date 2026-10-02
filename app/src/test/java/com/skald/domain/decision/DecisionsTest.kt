/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.decision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionsTest {

    @Test
    fun `labels are consecutive capital letters`() {
        assertEquals(listOf("A", "B", "C"), Decisions.labels(3))
        assertEquals(16, Decisions.labels(Decisions.MAX_OPTIONS).size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `more options than labels is rejected`() {
        Decisions.labels(Decisions.MAX_OPTIONS + 1)
    }

    @Test
    fun `probabilities sum to one and keep the logit order`() {
        val p = Decisions.probabilities(floatArrayOf(2f, 0f, -1f))!!
        assertEquals(1f, p.sum(), 1e-5f)
        assertTrue(p[0] > p[1] && p[1] > p[2])
    }

    @Test
    fun `higher temperature flattens the distribution`() {
        val sharp = Decisions.probabilities(floatArrayOf(3f, 0f), temperature = 1f)!!
        val soft = Decisions.probabilities(floatArrayOf(3f, 0f), temperature = 3f)!!
        assertTrue(soft[0] < sharp[0])
    }

    @Test
    fun `huge logits do not overflow`() {
        val p = Decisions.probabilities(floatArrayOf(1e4f, 1e4f - 1f))!!
        assertEquals(1f, p.sum(), 1e-5f)
    }

    @Test
    fun `an unspellable label gets zero probability`() {
        val p = Decisions.probabilities(floatArrayOf(1f, Float.NEGATIVE_INFINITY))!!
        assertEquals(1f, p[0], 1e-6f)
        assertEquals(0f, p[1], 0f)
    }

    @Test
    fun `nothing finite means no decision`() {
        assertNull(Decisions.probabilities(floatArrayOf(Float.NEGATIVE_INFINITY, Float.NaN)))
        assertNull(Decisions.probabilities(floatArrayOf()))
    }

    @Test
    fun `decide picks the best option with its confidence`() {
        val d = Decisions.decide(listOf("yes", "no"), floatArrayOf(0f, 4f), temperature = 1f)!!
        assertEquals("no", d.best)
        assertTrue(d.confidence > 0.95f)
        assertEquals(d.confidence, d.probabilityOf("no"), 0f)
        assertEquals(listOf("no", "yes"), d.ranked().map { it.first })
    }

    @Test
    fun `decide refuses mismatched or missing logits`() {
        assertNull(Decisions.decide(listOf("a", "b"), floatArrayOf(1f)))
        assertNull(Decisions.decide(listOf("a", "b"), null))
    }

    @Test
    fun `similarities are sharpened before softmax`() {
        val p = Decisions.fromSimilarities(floatArrayOf(0.62f, 0.48f))!!
        // A raw softmax over 0.62 vs 0.48 is ~53/47; sharpened it commits.
        assertTrue(p[0] > 0.9f)
    }

    @Test
    fun `choice prompt lists labelled options and ends with the instruction`() {
        val prompt = Decisions.choicePrompt("Some text.", "Which?", listOf("first", "second"))
        assertTrue(prompt.contains("A. first\nB. second\n"))
        assertTrue(prompt.endsWith("Answer with the letter of the correct option only."))
    }

    @Test
    fun `chat template ends exactly where the answer starts`() {
        val prompt = Decisions.chatMl("sys", "user")
        assertTrue(prompt.endsWith("<|im_start|>assistant\n"))
    }
}
