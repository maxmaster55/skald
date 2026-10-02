/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration.analysis

import com.skald.domain.decision.Decision
import com.skald.domain.tts.narration.Gender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Maps a decision over [CharacterKind] to a cast verdict. The thresholds decide
 * who enters the character database and which voice they get, so they are
 * pinned here.
 */
class CharacterDecisionVerdictTest {

    // Order matches CharacterKind: male, female, unclear, not a person.
    private fun decision(m: Float, f: Float, u: Float, n: Float) =
        Decision(CharacterKind.entries.toList(), floatArrayOf(m, f, u, n))

    @Test
    fun `confident male is a male character`() {
        val v = verdictFromDecision(decision(0.85f, 0.05f, 0.05f, 0.05f))!!
        assertTrue(v.isCharacter)
        assertEquals(Gender.MALE, v.gender)
    }

    @Test
    fun `confident female is a female character`() {
        val v = verdictFromDecision(decision(0.05f, 0.85f, 0.05f, 0.05f))!!
        assertTrue(v.isCharacter)
        assertEquals(Gender.FEMALE, v.gender)
    }

    @Test
    fun `not a person is rejected`() {
        val v = verdictFromDecision(decision(0.05f, 0.05f, 0.05f, 0.85f))!!
        assertFalse(v.isCharacter)
    }

    @Test
    fun `person mass below half is rejected`() {
        // The people options total only 0.45 against 0.55 for not-a-person.
        val v = verdictFromDecision(decision(0.25f, 0.1f, 0.1f, 0.55f))!!
        assertFalse(v.isCharacter)
    }

    @Test
    fun `split person vote still beats a plurality for not-a-person`() {
        // Not-a-person is the single most likely option, but the people total 0.6.
        val v = verdictFromDecision(decision(0.3f, 0.3f, 0f, 0.4f))!!
        assertTrue(v.isCharacter)
        assertEquals(Gender.UNKNOWN, v.gender)
    }

    @Test
    fun `torn between male and female is a character of unknown gender`() {
        // Person mass 0.9, but the best person option holds only 0.5 of it.
        val v = verdictFromDecision(decision(0.45f, 0.4f, 0.05f, 0.1f))!!
        assertTrue(v.isCharacter)
        assertEquals(Gender.UNKNOWN, v.gender)
    }

    @Test
    fun `gender above the confidence share is trusted`() {
        // male share = 0.6 / 0.9, comfortably over 0.6
        val v = verdictFromDecision(decision(0.6f, 0.15f, 0.15f, 0.10f))!!
        assertTrue(v.isCharacter)
        assertEquals(Gender.MALE, v.gender)
    }

    @Test
    fun `unclear option wins gives unknown gender`() {
        val v = verdictFromDecision(decision(0.1f, 0.1f, 0.7f, 0.1f))!!
        assertTrue(v.isCharacter)
        assertEquals(Gender.UNKNOWN, v.gender)
    }

    @Test
    fun `decision without person options has no verdict`() {
        val d = Decision(listOf(CharacterKind.NOT_PERSON), floatArrayOf(1f))
        assertEquals(null, verdictFromDecision(d))
        assertNotNull(verdictFromDecision(decision(1f, 0f, 0f, 0f)))
    }
}
