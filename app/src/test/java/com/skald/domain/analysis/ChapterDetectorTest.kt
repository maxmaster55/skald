/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chapter detector only ever runs on unstructured text — a novel imported as
 * .txt — so these cases are the ones that actually decide whether such a book
 * gets navigation at all. Pure logic, no Android, so it runs in milliseconds.
 */
class ChapterDetectorTest {

    @Test
    fun `finds conventional chapter headings`() {
        val lines = listOf(
            "Chapter 1",
            "It was a bright cold day in April.",
            "The clocks were striking thirteen.",
            "Chapter 2",
            "Down the corridor a poster stared."
        )

        val headings = ChapterDetector.detect(lines)

        assertEquals(listOf(0, 3), headings.map { it.lineIndex })
    }

    @Test
    fun `recognises abbreviated online chapter labels`() {
        assertTrue(ChapterDetector.isExplicitChapterHeading("CH 2"))
        assertTrue(ChapterDetector.isExplicitChapterHeading("Chapter 27 — A New Dawn"))
        assertTrue(ChapterDetector.isExplicitChapterHeading("Chap. IV: Arrival"))
        assertTrue(!ChapterDetector.isExplicitChapterHeading("Chapter in his life"))
    }

    @Test
    fun `does not treat prose beginning with a keyword as a heading`() {
        val lines = listOf(
            "Part of him wanted to turn back, but the rest of him kept walking " +
                "down the lane towards the house he had not seen in twenty years."
        )

        assertTrue(ChapterDetector.detect(lines).isEmpty())
    }

    @Test
    fun `recognises roman numerals and bare numbers on their own line`() {
        val lines = listOf("IV", "He waited.", "17", "She did not.")

        assertEquals(listOf(0, 2), ChapterDetector.detect(lines).map { it.lineIndex })
    }

    @Test
    fun `merges a heading with the subtitle that follows it`() {
        val lines = listOf(
            "Chapter 3",
            "In Which Nothing Happens",
            "The morning passed quietly."
        )

        val headings = ChapterDetector.detect(lines)

        assertEquals(1, headings.size)
        assertEquals("Chapter 3 — In Which Nothing Happens", headings.first().title)
    }

    @Test
    fun `ignores ordinary sentences`() {
        val lines = listOf(
            "He opened the door.",
            "\"You're late,\" she said.",
            "The rain had not stopped all week, and the roads were washed out."
        )

        assertTrue(ChapterDetector.detect(lines).isEmpty())
    }
}
