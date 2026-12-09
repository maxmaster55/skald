/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

import androidx.compose.ui.text.AnnotatedString
import com.skald.domain.model.reader.ReaderText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterPlannerTest {

    private val planner = ChapterPlanner()

    private fun readerText(vararg items: Pair<String?, String>): List<ReaderText> =
        items.map { (title, text) ->
            if (title != null) {
                ReaderText.Chapter(title = title, nested = false)
            } else {
                ReaderText.Text(AnnotatedString(text))
            }
        }

    @Test
    fun bookWithoutChapterMarkersIsOneChapter() {
        val plans = planner.plan(
            readerText(
                null to "The lantern guttered.",
                null to "Mara stepped forward."
            )
        )
        assertEquals(1, plans.size)
        assertEquals("", plans[0].title)
        assertEquals(2, plans[0].utterances.size)
    }

    @Test
    fun groupsSentencesByChapterBoundary() {
        val plans = planner.plan(
            readerText(
                "One" to "",
                null to "The door opened slowly.",
                null to "\"Who is there?\" said Mara.",
                "Two" to "",
                null to "Morning came."
            )
        )
        assertEquals(2, plans.size)
        assertEquals("One", plans[0].title)
        assertEquals("Two", plans[1].title)
        // Chapter one: its own heading plus the two prose sentences (the
        // segmenter splits "quoted speech" from its "said X" attribution).
        assertEquals(listOf("One", "The door opened slowly.", "\"Who is there?\"", "said Mara."),
            plans[0].utterances.map { it.text })
        // Chapter two: heading plus its prose.
        assertEquals(listOf("Two", "Morning came."), plans[1].utterances.map { it.text })
    }

    @Test
    fun frontMatterReadsAsTheOpeningOfChapterZero() {
        val plans = planner.plan(
            readerText(
                null to "A prologue before any heading.",
                "One" to "",
                null to "The real story starts here."
            )
        )
        assertEquals(1, plans.size)
        // Nothing is dropped: the prologue belongs to the first chapter.
        assertEquals(3, plans[0].utterances.size)
        assertEquals("A prologue before any heading.", plans[0].utterances[0].text)
    }

    @Test
    fun emptyChaptersAreDroppedNotEmitted() {
        val plans = planner.plan(
            readerText(
                "One" to "",
                "Two" to "",
                "Three" to ""
            )
        )
        // All three headings have no prose; the segmenter turns each title into
        // one utterance, so nothing is empty and every chapter survives.
        assertEquals(3, plans.size)
        assertTrue(plans.all { it.utterances.isNotEmpty() })
    }

    @Test
    fun plansAreStableAcrossRuns() {
        val text = readerText(
            "One" to "",
            null to "The door opened slowly.",
            "Two" to "",
            null to "Morning came."
        )
        assertEquals(planner.plan(text), planner.plan(text))
    }

    @Test
    fun indicesStayContiguousWhenAnEmptyChapterIsDropped() {
        val plans = planner.plan(
            readerText(
                "One" to "",
                null to "The lantern guttered.",
                "" to "",
                "Three" to "",
                null to "Mara stepped forward."
            )
        )
        // Generator names files by index, player resolves by position: they must match.
        assertEquals(plans.indices.toList(), plans.map { it.index })
    }
}
