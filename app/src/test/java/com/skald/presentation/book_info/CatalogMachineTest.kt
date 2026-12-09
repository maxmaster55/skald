/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.book_info

import com.skald.core.ui.UIText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogMachineTest {

    private val err = UIText.StringValue("timeout")
    private val refreshing = CatalogPhase.Refreshing("Webnovel")
    private val failed = CatalogPhase.Failed("Webnovel", err)
    private val off = CatalogPhase.SourceDisabled("Webnovel")
    private val all = listOf(CatalogPhase.Idle, refreshing, failed, off)

    private fun step(phase: CatalogPhase, event: CatalogEvent) = CatalogMachine.reduce(phase, event)

    @Test
    fun `refresh asks an enabled source once`() {
        listOf(CatalogPhase.Idle, failed, off).forEach {
            val t = step(it, CatalogEvent.Refresh("Webnovel", enabled = true))
            assertEquals(refreshing, t.state)
            assertEquals(listOf(CatalogEffect.AskSource), t.effects)
        }
        val again = step(refreshing, CatalogEvent.Refresh("Webnovel", enabled = true))
        assertEquals(refreshing, again.state)
        assertTrue(again.effects.isEmpty())
    }

    @Test
    fun `a disabled source is never asked`() {
        listOf(CatalogPhase.Idle, failed, off).forEach {
            val t = step(it, CatalogEvent.Refresh("Webnovel", enabled = false))
            assertEquals(off, t.state)
            assertTrue(t.effects.isEmpty())
        }
    }

    @Test
    fun `an answer ends refreshing`() {
        assertEquals(CatalogPhase.Idle, step(refreshing, CatalogEvent.Refreshed).state)
        assertEquals(failed, step(refreshing, CatalogEvent.RefreshFailed(err)).state)
    }

    @Test
    fun `late answers outside refreshing change nothing`() {
        (all - refreshing).forEach {
            assertEquals(it, step(it, CatalogEvent.Refreshed).state)
            assertEquals(it, step(it, CatalogEvent.RefreshFailed(UIText.StringValue("late"))).state)
        }
    }

    @Test
    fun `not now clears a notice only`() {
        assertEquals(CatalogPhase.Idle, step(failed, CatalogEvent.Dismiss).state)
        assertEquals(CatalogPhase.Idle, step(off, CatalogEvent.Dismiss).state)
        assertEquals(refreshing, step(refreshing, CatalogEvent.Dismiss).state)
        assertEquals(CatalogPhase.Idle, step(CatalogPhase.Idle, CatalogEvent.Dismiss).state)
    }

    @Test
    fun `invariant - only refreshing reports refreshing`() {
        all.forEach { assertEquals(it == refreshing, it.isRefreshing) }
    }
}
