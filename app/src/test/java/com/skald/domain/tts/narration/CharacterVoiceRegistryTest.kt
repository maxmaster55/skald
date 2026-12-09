/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration

import com.skald.domain.tts.TtsVoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterVoiceRegistryTest {

    private fun voices(n: Int) = (0 until n).map { TtsVoice(it, "V$it", "en-US") }

    @Test
    fun narratorAlwaysGetsTheNarratorVoice() {
        val registry = CharacterVoiceRegistry(narratorVoiceId = 3, availableVoices = voices(10))
        assertEquals(3, registry.voiceFor(Speaker.Narrator))
    }

    @Test
    fun charactersGetDistinctNonNarratorVoices() {
        val registry = CharacterVoiceRegistry(narratorVoiceId = 0, availableVoices = voices(10))
        val elara = registry.voiceFor(Speaker.Character("Elara"))
        val marcus = registry.voiceFor(Speaker.Character("Marcus"))
        assertNotEquals(elara, marcus)
        assertNotEquals(0, elara)
        assertNotEquals(0, marcus)
    }

    @Test
    fun sameCharacterKeepsItsVoice() {
        val registry = CharacterVoiceRegistry(narratorVoiceId = 0, availableVoices = voices(10))
        val first = registry.voiceFor(Speaker.Character("Elara"))
        registry.voiceFor(Speaker.Character("Marcus"))
        val again = registry.voiceFor(Speaker.Character("Elara"))
        assertEquals(first, again)
    }

    @Test
    fun singleVoiceEngineFallsBackToNarrator() {
        val registry = CharacterVoiceRegistry(narratorVoiceId = 0, availableVoices = voices(1))
        assertEquals(0, registry.voiceFor(Speaker.Character("Elara")))
        assertEquals(0, registry.voiceFor(Speaker.Narrator))
    }

    @Test
    fun restoredAssignmentsArePreserved() {
        val registry = CharacterVoiceRegistry(
            narratorVoiceId = 0,
            availableVoices = voices(10),
            initialAssignments = mapOf("Elara" to 7)
        )
        assertEquals(7, registry.voiceFor(Speaker.Character("Elara")))
    }

    @Test
    fun staleAssignmentsBeyondVoiceRangeAreDropped() {
        val registry = CharacterVoiceRegistry(
            narratorVoiceId = 0,
            availableVoices = voices(5),
            initialAssignments = mapOf("Elara" to 99)
        )
        // 99 no longer exists; Elara should get a fresh in-range voice instead.
        val assigned = registry.voiceFor(Speaker.Character("Elara"))
        assertTrue(assigned in 1..4)
    }

    @Test
    fun manualOverrideWins() {
        val registry = CharacterVoiceRegistry(narratorVoiceId = 0, availableVoices = voices(10))
        registry.assign("Elara", 5)
        assertEquals(5, registry.voiceFor(Speaker.Character("Elara")))
    }

    @Test
    fun exhaustedPoolNeverReusesTheUnknownSpeakerVoice() {
        val registry = CharacterVoiceRegistry(narratorVoiceId = 0, availableVoices = voices(3))
        val unknown = registry.voiceFor(Speaker.UnknownSpeaker)
        val cast = (1..6).map { registry.voiceFor(Speaker.Character("C$it")) }
        assertTrue(cast.none { it == unknown || it == 0 })
    }
}
