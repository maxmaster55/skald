/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.library

import com.skald.domain.network.NetworkStatus.Offline
import com.skald.domain.network.NetworkStatus.Online
import com.skald.presentation.library.LibraryLoadEvent.Failed
import com.skald.presentation.library.LibraryLoadEvent.Loaded
import com.skald.presentation.library.LibraryLoadEvent.Network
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

    /* Network - - - - - - - - - - - - - - - - */

    private fun home(phase: LibraryPhase, offline: Boolean) =
        LibraryHome(phase, if (offline) Offline else Online)

    @Test
    fun `going offline keeps the phase and emits nothing`() {
        all.forEach {
            val t = LibraryMachine.reduce(home(it, offline = false), Network(Offline))
            assertEquals(home(it, offline = true), t.state)
            assertTrue(t.effects.isEmpty())
        }
    }

    @Test
    fun `reconnecting over a settled list rescans in the background`() {
        listOf(LibraryPhase.Content, LibraryPhase.Empty, LibraryPhase.Error("x")).forEach {
            val t = LibraryMachine.reduce(home(it, offline = true), Network(Online))
            assertEquals(home(it, offline = false), t.state)
            assertEquals(listOf(LibraryLoadEffect.Scan), t.effects)
        }
    }

    @Test
    fun `reconnecting during a scan does not start another`() {
        listOf(LibraryPhase.Loading, LibraryPhase.Refreshing).forEach {
            val t = LibraryMachine.reduce(home(it, offline = true), Network(Online))
            assertEquals(home(it, offline = false), t.state)
            assertTrue(t.effects.isEmpty())
        }
    }

    @Test
    fun `repeated network status is a no-op`() {
        all.forEach { phase ->
            listOf(true, false).forEach { offline ->
                val h = home(phase, offline)
                val t = LibraryMachine.reduce(h, Network(if (offline) Offline else Online))
                assertEquals(h, t.state)
                assertTrue(t.effects.isEmpty())
            }
        }
    }

    @Test
    fun `load events keep the network axis`() {
        val t = LibraryMachine.reduce(home(LibraryPhase.Loading, offline = true), Loaded(2))
        assertEquals(home(LibraryPhase.Content, offline = true), t.state)
        val f = LibraryMachine.reduce(home(LibraryPhase.Refreshing, offline = true), Failed("io", hasBooks = true))
        assertEquals(home(LibraryPhase.Content, offline = true), f.state)
    }

    @Test
    fun `offline home shows only over a visible list`() {
        assertTrue(home(LibraryPhase.Content, offline = true).showsOfflineHome)
        assertTrue(home(LibraryPhase.Refreshing, offline = true).showsOfflineHome)
        listOf(LibraryPhase.Loading, LibraryPhase.Empty, LibraryPhase.Error("x")).forEach {
            assertFalse(home(it, offline = true).showsOfflineHome)
        }
        all.forEach { assertFalse(home(it, offline = false).showsOfflineHome) }
    }

    @Test
    fun `phase-only reducer ignores network events`() {
        all.forEach { assertEquals(it, step(it, Network(Offline)).state) }
    }
}
