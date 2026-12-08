/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.chapters

import com.skald.presentation.chapters.ChaptersLoadEvent.ChaptersArrived
import com.skald.presentation.chapters.ChaptersLoadEvent.QueryChanged
import com.skald.presentation.chapters.ChaptersLoadEvent.SearchFinished
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaptersMachineTest {

    private val all = listOf(ChaptersPhase.Loading, ChaptersPhase.Searching, ChaptersPhase.Content, ChaptersPhase.Empty)

    private fun step(phase: ChaptersPhase, event: ChaptersLoadEvent) = ChaptersMachine.reduce(phase, event)

    @Test
    fun `chapters without a query list directly`() {
        all.forEach {
            assertEquals(ChaptersPhase.Content, step(it, ChaptersArrived(4, "")).state)
            assertEquals(ChaptersPhase.Empty, step(it, ChaptersArrived(0, " ")).state)
            assertTrue(step(it, ChaptersArrived(4, "")).effects.isEmpty())
        }
    }

    @Test
    fun `chapters under an active query re-run the search`() {
        all.forEach {
            val t = step(it, ChaptersArrived(4, "dragon"))
            assertEquals(ChaptersPhase.Searching, t.state)
            assertEquals(listOf(ChaptersLoadEffect.RunSearch("dragon")), t.effects)
        }
    }

    @Test
    fun `typing a query searches, clearing it keeps the phase`() {
        all.forEach {
            assertEquals(ChaptersPhase.Searching, step(it, QueryChanged("a")).state)
            assertEquals(it, step(it, QueryChanged("")).state)
        }
    }

    @Test
    fun `search results settle the list`() {
        listOf(ChaptersPhase.Searching, ChaptersPhase.Content, ChaptersPhase.Empty).forEach {
            assertEquals(ChaptersPhase.Content, step(it, SearchFinished(2)).state)
            assertEquals(ChaptersPhase.Empty, step(it, SearchFinished(0)).state)
        }
    }

    @Test
    fun `an empty answer before the list arrives does not claim no chapters`() {
        assertEquals(ChaptersPhase.Loading, step(ChaptersPhase.Loading, SearchFinished(0)).state)
        assertEquals(ChaptersPhase.Content, step(ChaptersPhase.Loading, SearchFinished(3)).state)
    }

    @Test
    fun `invariant - only chapters arriving under a query emit effects`() {
        all.forEach {
            assertTrue(step(it, QueryChanged("x")).effects.isEmpty())
            assertTrue(step(it, SearchFinished(1)).effects.isEmpty())
        }
    }

    @Test
    fun `analysis status starts not loaded`() {
        assertEquals(AnalysisStatus.NotLoaded, ChaptersState().analysis)
        assertEquals(ChaptersPhase.Loading, ChaptersState().phase)
    }
}
