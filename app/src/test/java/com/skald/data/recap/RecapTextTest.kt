/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.recap

import androidx.compose.ui.text.AnnotatedString
import com.skald.domain.model.reader.ReaderText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapTextTest {

    private fun text(vararg items: String): List<ReaderText> = items.map {
        if (it.startsWith("#")) ReaderText.Chapter(title = it.removePrefix("#"), nested = false)
        else ReaderText.Text(AnnotatedString(it))
    }

    @Test
    fun `nothing after the position is ever read`() {
        // The spoiler guarantee: the recap's source ends at the reader.
        val book = text("#One", "Ann left.", "Ben stayed.", "#Two", "The twist.")
        assertEquals(listOf("Ann left.", "Ben stayed."), recentPassages(book, 2, 1_000))
    }

    @Test
    fun `the budget keeps the most recent paragraphs`() {
        val book = text("First paragraph.", "Second paragraph.", "Third paragraph.")
        assertEquals(listOf("Third paragraph."), recentPassages(book, 2, 20))
    }

    @Test
    fun `one long paragraph is trimmed from the front`() {
        val book = text("x".repeat(50) + "END")
        val passage = recentPassages(book, 0, 10).single()
        assertEquals(10, passage.length)
        assertTrue(passage.endsWith("END"))
    }

    @Test
    fun `chapter titles are not passages`() {
        assertEquals(listOf("Ann left."), recentPassages(text("#One", "Ann left.", "#Two"), 2, 1_000))
    }

    @Test
    fun `the current chapter is the closest one before the position`() {
        val book = text("#One", "a", "#Two", "b", "c")
        assertEquals("Two", chapterAt(book, 4))
        assertEquals("One", chapterAt(book, 1))
        assertNull(chapterAt(text("a", "b"), 1))
    }

    @Test
    fun `a sentence cut off by the token limit is dropped`() {
        assertEquals(
            "Ann left the house.",
            cleanSummary("Summary: Ann left the house. Then she went to")
        )
    }

    @Test
    fun `a title's period is not a sentence end`() {
        assertEquals(
            "Elizabeth met Mr. Darcy at the ball.",
            cleanSummary("Elizabeth met Mr. Darcy at the ball. She was surprised to learn that Mr.")
        )
    }

    @Test
    fun `repeated sentences are removed and the length is capped`() {
        val raw = "Ann ran. Ann ran. Ben hid. Cy sang. Di wept. Ed left."
        assertEquals("Ann ran. Ben hid. Cy sang. Di wept.", cleanSummary(raw))
    }
}
