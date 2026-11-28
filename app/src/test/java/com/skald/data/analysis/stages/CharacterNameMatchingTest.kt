/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Names are stored without the honorific's period ("Mr Darcy") but appear in
 * the book with it; before these helpers every Mr, Mrs and Dr was dropped as a
 * character who never appears.
 */
class CharacterNameMatchingTest {

    @Test
    fun `an honorific name is also searched with its period`() {
        assertEquals(listOf("mr darcy", "mr. darcy"), spellingsOf("mr darcy"))
        assertEquals(listOf("mrs bennet", "mrs. bennet"), spellingsOf("mrs bennet"))
    }

    @Test
    fun `other names have one spelling`() {
        assertEquals(listOf("elizabeth"), spellingsOf("elizabeth"))
        assertEquals(listOf("jabez wilson"), spellingsOf("jabez wilson"))
    }

    @Test
    fun `a bare title is not a character`() {
        assertTrue(isBareTitle("Mr"))
        assertTrue(isBareTitle("Mrs."))
        assertTrue(isBareTitle("Lady"))
        assertFalse(isBareTitle("Lady Catherine"))
        assertFalse(isBareTitle("Darcy"))
    }
}
