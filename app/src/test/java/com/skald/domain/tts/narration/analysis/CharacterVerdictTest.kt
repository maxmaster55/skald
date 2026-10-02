/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration.analysis

import com.skald.domain.tts.narration.Gender
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The verdict parser decides who survives into the character database, so a
 * silent format drift here empties the cast. These are the shapes a 0.5B model
 * actually produces.
 */
class CharacterVerdictTest {

    @Test
    fun `reads a clean verdict block`() {
        val verdicts = parseCharacterVerdicts(
            """
            Fang Yuan | yes | male
            Mo Yan | yes | female
            Gu Master | no | unknown
            """.trimIndent()
        )

        assertEquals(3, verdicts.size)
        assertTrue(verdicts.getValue("fang yuan").isCharacter)
        assertEquals(Gender.FEMALE, verdicts.getValue("mo yan").gender)
        assertTrue(!verdicts.getValue("gu master").isCharacter)
    }

    @Test
    fun `survives preamble the model adds`() {
        // Small models prefix chatter often enough that line-position parsing
        // loses answers.
        val verdicts = parseCharacterVerdicts(
            "Sure! Here are the results:\n\nChi Cheng | yes | male\nDark | no | unknown"
        )

        assertEquals(2, verdicts.size)
        assertTrue(verdicts.getValue("chi cheng").isCharacter)
    }

    @Test
    fun `is case insensitive on the name`() {
        val verdicts = parseCharacterVerdicts("JIA FU | Yes | Male")
        assertTrue(verdicts.getValue("jia fu").isCharacter)
        assertEquals(Gender.MALE, verdicts.getValue("jia fu").gender)
    }

    @Test
    fun `ignores lines that are not verdicts`() {
        val verdicts = parseCharacterVerdicts("I could not determine any characters.")
        assertTrue(verdicts.isEmpty())
    }

    @Test
    fun `an unanswered candidate has no verdict so the caller can drop it`() {
        val verdicts = parseCharacterVerdicts("Fang Yuan | yes | male")
        assertNull(verdicts["wang er"])
    }

    @Test
    fun `names with periods and accents are read`() {
        val verdicts = parseCharacterVerdicts("Mr. Darcy | yes | male\nZoë | yes | female")

        assertEquals(Gender.MALE, verdicts[verdictKey("Mr Darcy")]?.gender)
        assertEquals(Gender.FEMALE, verdicts[verdictKey("Zoë")]?.gender)
    }
}
