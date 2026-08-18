/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import com.skald.domain.model.analysis.CharacterImportance
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Importance gates the only network-touching stage in the app, so it decides who
 * gets searched for and who is left alone.
 */
class CharacterImportanceTest {

    @Test
    fun `the lead of a short book is still a lead`() {
        // Relative, not absolute: 40 mentions in a novella must rank like 4,000
        // in an epic, or every character in a short book would be minor.
        assertEquals(
            CharacterImportance.MAIN,
            importanceOf(mentions = 40, topMentions = 40, span = 0.9f)
        )
    }

    @Test
    fun `a figure who dominates one arc is not a lead`() {
        assertEquals(
            CharacterImportance.IMPORTANT,
            importanceOf(mentions = 90, topMentions = 100, span = 0.05f)
        )
    }

    @Test
    fun `a recurring side character is important`() {
        assertEquals(
            CharacterImportance.IMPORTANT,
            importanceOf(mentions = 15, topMentions = 100, span = 0.6f)
        )
    }

    @Test
    fun `a walk-on part is minor and so never searched for`() {
        assertEquals(
            CharacterImportance.MINOR,
            importanceOf(mentions = 3, topMentions = 100, span = 0.02f)
        )
    }

    @Test
    fun `no mentions is unknown rather than minor`() {
        assertEquals(
            CharacterImportance.UNKNOWN,
            importanceOf(mentions = 0, topMentions = 100, span = 0f)
        )
    }
}
