/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.genre

import org.junit.Assert.assertEquals
import org.junit.Test

class GenreSelectionTest {

    private val ranked = listOf("Fantasy" to 0.6f, "Adventure" to 0.25f, "Horror" to 0.1f, "Mystery" to 0.05f)

    @Test
    fun keepsOnlyGenresAtOrAboveThreshold() {
        assertEquals(
            listOf("Fantasy", "Adventure"),
            selectGenres(ranked, emptyList(), max = 3, threshold = 0.15f)
        )
    }

    @Test
    fun alwaysKeepsTopEvenBelowThreshold() {
        val flat = listOf("Romance" to 0.08f, "Mystery" to 0.07f)
        assertEquals(listOf("Romance"), selectGenres(flat, emptyList(), 3, 0.15f))
    }

    @Test
    fun heuristicFillsRemainingSlotsWithoutDuplicates() {
        assertEquals(
            listOf("Fantasy", "Adventure", "Thriller"),
            selectGenres(ranked, listOf("fantasy", "Thriller", "Romance"), 3, 0.15f)
        )
    }

    @Test
    fun respectsMax() {
        val many = listOf("A" to 0.3f, "B" to 0.3f, "C" to 0.2f, "D" to 0.2f)
        assertEquals(listOf("A", "B"), selectGenres(many, listOf("E"), 2, 0.15f))
    }

    @Test
    fun emptyRankedFallsBackToHeuristic() {
        assertEquals(listOf("Horror"), selectGenres(emptyList(), listOf("Horror"), 3, 0.15f))
    }
}
