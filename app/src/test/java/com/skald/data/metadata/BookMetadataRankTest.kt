/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ranking decides whose cover ends up on someone's library card. A wrong cover
 * is worse than a blank one, so the interesting cases are the rejections.
 */
class BookMetadataRankTest {

    private fun candidate(title: String, author: String, cover: Long? = 1L) = BookCandidate(
        source = MetadataSource.OPEN_LIBRARY,
        sourceId = "/works/$title",
        title = title,
        authors = listOf(author),
        firstPublishYear = 1813,
        coverUrl = cover?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg" },
        sourceUrl = "https://openlibrary.org/works/$title"
    )

    @Test
    fun `an exact title and author wins`() {
        val ranked = rankCandidates(
            listOf(
                candidate("Pride and Prejudice and Zombies", "Seth Grahame-Smith"),
                candidate("Pride and Prejudice", "Jane Austen")
            ),
            queryTitle = "Pride and Prejudice",
            queryAuthor = "Jane Austen"
        )

        assertEquals("Pride and Prejudice", ranked.first().title)
    }

    @Test
    fun `punctuation and case do not break a match`() {
        val ranked = rankCandidates(
            listOf(candidate("The Clockmaker's Bargain", "A. Writer")),
            queryTitle = "the clockmakers bargain",
            queryAuthor = "A. Writer"
        )

        assertTrue(ranked.isNotEmpty())
    }

    @Test
    fun `an unrelated book is rejected rather than guessed at`() {
        val ranked = rankCandidates(
            listOf(candidate("Moby Dick", "Herman Melville")),
            queryTitle = "Pride and Prejudice",
            queryAuthor = "Jane Austen"
        )

        assertTrue("a wrong cover is worse than none", ranked.isEmpty())
    }

    @Test
    fun `a title match with the wrong author is not enough on its own`() {
        // Same title, different author: too weak to put artwork on someone's shelf.
        val ranked = rankCandidates(
            listOf(candidate("Bargain", "Someone Else", cover = null)),
            queryTitle = "The Clockmakers Bargain",
            queryAuthor = "A. Writer"
        )

        assertTrue(ranked.isEmpty())
    }
}
