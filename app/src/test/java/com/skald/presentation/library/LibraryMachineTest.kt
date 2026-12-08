/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.library

import com.skald.presentation.library.LibraryLoadEvent.Failed
import com.skald.presentation.library.LibraryLoadEvent.Loaded
import com.skald.presentation.library.LibraryLoadEvent.Refresh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryMachineTest {

    private val all = listOf(
        LibraryPhase.Loading,
        LibraryPhase.Refreshing,
        LibraryPhase.Content,
        LibraryPhase.Empty,
        LibraryPhase.Error("boom")
    )

    private fun step(phase: LibraryPhase, event: LibraryLoadEvent) = LibraryMachine.reduce(phase, event)

    @Test
    fun `initial refresh from any phase shows loading and scans`() {
        all.forEach {
            val t = step(it, Refresh(initial = true))
            assertEquals(LibraryPhase.Loading, t.state)
            assertEquals(listOf(LibraryLoadEffect.Scan), t.effects)
        }
    }

    @Test
    fun `background refresh keeps the list and scans`() {
        listOf(LibraryPhase.Content, LibraryPhase.Empty, LibraryPhase.Error("x"), LibraryPhase.Refreshing).forEach {
            val t = step(it, Refresh(initial = false))
            assertEquals(LibraryPhase.Refreshing, t.state)
            assertEquals(listOf(LibraryLoadEffect.Scan), t.effects)
        }
    }

    @Test
    fun `background refresh during first load stays loading`() {
        assertEquals(LibraryPhase.Loading, step(LibraryPhase.Loading, Refresh(initial = false)).state)
    }

    @Test
    fun `loaded books go to content and no books to empty`() {
        listOf(LibraryPhase.Loading, LibraryPhase.Refreshing).forEach {
            assertEquals(LibraryPhase.Content, step(it, Loaded(3)).state)
            assertEquals(LibraryPhase.Empty, step(it, Loaded(0)).state)
        }
    }

    @Test
    fun `stale results outside a scan are ignored`() {
        listOf(LibraryPhase.Content, LibraryPhase.Empty, LibraryPhase.Error("x")).forEach {
            assertEquals(it, step(it, Loaded(5)).state)
            assertEquals(it, step(it, Failed("late", hasBooks = false)).state)
        }
    }

    @Test
    fun `failure with books keeps content, without books shows error`() {
        assertEquals(LibraryPhase.Content, step(LibraryPhase.Refreshing, Failed("io", hasBooks = true)).state)
        assertEquals(LibraryPhase.Error("io"), step(LibraryPhase.Loading, Failed("io", hasBooks = false)).state)
    }

    @Test
    fun `invariant - only refresh emits effects`() {
        all.forEach {
            assertTrue(step(it, Loaded(1)).effects.isEmpty())
            assertTrue(step(it, Failed("x", true)).effects.isEmpty())
        }
    }

    @Test
    fun `invariant - loading implies refreshing, settled phases are neither`() {
        assertTrue(LibraryPhase.Loading.isLoading && LibraryPhase.Loading.isRefreshing)
        assertTrue(LibraryPhase.Refreshing.isRefreshing && !LibraryPhase.Refreshing.isLoading)
        listOf(LibraryPhase.Content, LibraryPhase.Empty, LibraryPhase.Error("x")).forEach {
            assertFalse(it.isLoading || it.isRefreshing)
        }
    }
}
