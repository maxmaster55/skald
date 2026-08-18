/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NarrationSegmenterTest {

    private val segmenter = NarrationSegmenter()

    private fun segment(vararg blocks: String): List<Utterance> =
        segmenter.segment(blocks.mapIndexed { i, t -> NarrationBlock(i, t) })

    @Test
    fun splitsIntoSentencesKeepingAbbreviations() {
        val utterances = segment("Dr. Smith went home. He was tired.")
        assertEquals(2, utterances.size)
        assertEquals("Dr. Smith went home.", utterances[0].text)
        assertEquals("He was tired.", utterances[1].text)
    }

    @Test
    fun plainProseIsNarration() {
        val utterances = segment("The lantern guttered and went out.")
        assertEquals(Speaker.Narrator, utterances.single().speaker)
    }

    @Test
    fun attributesTrailingSaidName() {
        val utterances = segment("\"We should go,\" said Elara.")
        assertEquals(Speaker.Character("Elara"), utterances.single().speaker)
    }

    @Test
    fun attributesLeadingNameSaid() {
        val utterances = segment("Marcus whispered, \"Not yet.\"")
        assertEquals(Speaker.Character("Marcus"), utterances.single().speaker)
    }

    @Test
    fun normalisesNameCasing() {
        val a = segment("\"Hi,\" said ELARA.").single().speaker
        val b = segment("\"Hi,\" said elara.").single().speaker
        assertEquals(a, b)
        assertEquals(Speaker.Character("Elara"), a)
    }

    @Test
    fun honorificNameIsAttributed() {
        val speaker = segment("\"Elementary,\" said Mr. Holmes.").single().speaker
        assertEquals(Speaker.Character("Mr Holmes"), speaker)
    }

    @Test
    fun unattributedQuoteIsUnknownNotGuessed() {
        val speaker = segment("\"Who is there in the dark of the hall?\"").single().speaker
        assertEquals(Speaker.UnknownSpeaker, speaker)
    }

    @Test
    fun bareContinuationReusesLastSpeaker() {
        val utterances = segment(
            "\"We should go,\" said Elara.",
            "\"Right now?\""
        )
        assertEquals(Speaker.Character("Elara"), utterances[0].speaker)
        // A bare follow-up line continues the same voice rather than jumping.
        assertEquals(Speaker.Character("Elara"), utterances[1].speaker)
    }

    @Test
    fun actionBeatAttributesFollowingBareQuote() {
        val utterances = segment("Marcus shook his head. \"Not yet.\"")
        // "Marcus shook his head." is narration; the bare quote after it is his.
        assertEquals(Speaker.Narrator, utterances[0].speaker)
        assertEquals(Speaker.Character("Marcus"), utterances[1].speaker)
    }

    @Test
    fun pronounSubjectIsNotAName() {
        val utterances = segment("He paused for a long moment. \"Now.\"")
        // "He" must not become a character; the quote stays unknown, not "He".
        assertEquals(Speaker.Narrator, utterances[0].speaker)
        assertNotEquals(Speaker.Character("He"), utterances[1].speaker)
    }

    @Test
    fun offsetsMapBackIntoTheBlock() {
        val block = "He paused. \"Now,\" said Marcus."
        val utterances = segmenter.segment(listOf(NarrationBlock(7, block)))
        assertTrue(utterances.all { it.blockIndex == 7 })
        // The reported span should reproduce the sentence text.
        val second = utterances[1]
        assertEquals(second.text, block.substring(second.startInBlock, second.endInBlock).trim())
    }
}
