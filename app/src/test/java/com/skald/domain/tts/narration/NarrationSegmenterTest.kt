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
        // ALL CAPS is a real convention in prose and still resolves to the
        // character. An all-lowercase word after "said" deliberately does not:
        // it is indistinguishable from "said to" or "said with", and accepting
        // it is what once produced a cast of 1,108 containing "Is" and "Was".
        val shouted = segment("\"Hi,\" said ELARA.").single().speaker
        assertEquals(Speaker.Character("Elara"), shouted)

        val lowercase = segment("\"Hi,\" said elara.").single().speaker
        assertNotEquals(Speaker.Character("Elara"), lowercase)
    }

    @Test
    fun ordinaryWordsAfterAVerbAreNotCharacters() {
        // "wanted to say" used to yield a character called "To".
        listOf(
            "He wanted to say something.",
            "It was said with feeling.",
            "She had told of the journey."
        ).forEach { prose ->
            val speakers = segment(prose).map { it.speaker }
            assertTrue(
                "Nothing in \"$prose\" is a character, got $speakers",
                speakers.all { it !is Speaker.Character }
            )
        }
    }

    @Test
    fun sentenceOpenersAreNotCharacters() {
        // Every sentence starts with a capital, so an action-beat pattern
        // proposes the first word of each one as a name.
        listOf(
            "Even though the rain had stopped, he waited. \"Now.\"",
            "All the lamps were lit. \"Come in.\"",
            "Would you believe it happened. \"Yes.\"",
            "Not a sound came from the hall. \"Quiet.\""
        ).forEach { prose ->
            val speakers = segment(prose).map { it.speaker }
            assertTrue(
                "No character should be cast from \"$prose\", got $speakers",
                speakers.none { it is Speaker.Character }
            )
        }
    }

    @Test
    fun trailingAdverbIsTrimmedFromAName() {
        // "Chen Coldly" was a character in a real run.
        val speaker = segment("\"Leave,\" Chen Coldly said.").single().speaker
        assertEquals(Speaker.Character("Chen"), speaker)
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
        // The action beat only names a speaker once Marcus has been attributed
        // explicitly somewhere. Without that corroboration the first word of
        // every narration sentence is a candidate, which in first-person prose
        // casts "See", "Turned" and "Swallowed" as characters.
        val utterances = segment(
            "\"We should go,\" said Marcus. Marcus shook his head. \"Not yet.\""
        )
        assertEquals(Speaker.Character("Marcus"), utterances[0].speaker)
        assertEquals(Speaker.Narrator, utterances[1].speaker)
        assertEquals(Speaker.Character("Marcus"), utterances[2].speaker)
    }

    @Test
    fun `an uncorroborated action beat does not invent a character`() {
        val utterances = segment("Swallowed hard against the fear. \"Not yet.\"")
        assertTrue(utterances.none { it.speaker is Speaker.Character })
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

    @Test
    fun `a question or exclamation keeps its attribution`() {
        val utterances = segment(
            "\u201cWhere is everyone?\u201d asked Mrs. Bennet.",
            "\"Run!\" shouted Tom."
        )

        assertEquals(2, utterances.size)
        assertEquals(Speaker.Character("Mrs Bennet"), utterances[0].speaker)
        assertEquals(Speaker.Character("Tom"), utterances[1].speaker)
    }
}
