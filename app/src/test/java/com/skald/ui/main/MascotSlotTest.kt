/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.main

import androidx.compose.ui.unit.dp
import com.maxmaster.materialmascot.engine.BotEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MascotSlotTest {

    @Test
    fun `library ball in the slot canvas keeps the vector renderer's diameter`() {
        listOf(40.dp, 42.dp, 52.dp, 96.dp, 140.dp, 240.dp).forEach { slot ->
            val drawnBody = MascotSlot.canvasForSlot(slot).value * BotEngine.RADIUS_FRACTION
            assertEquals("slot $slot", slot.value * 200f / 158f, drawnBody, 1e-3f)
        }
    }

    @Test
    fun `canvas side is the wanted body over the library radius fraction`() {
        assertEquals(100f / BotEngine.RADIUS_FRACTION, MascotSlot.canvasFor(100.dp).value, 1e-3f)
    }

    @Test
    fun `canvas overflows its slot so ears, props and motion keep their margin`() {
        val slot = 40.dp
        val canvas = MascotSlot.canvasForSlot(slot)
        assertTrue("canvas $canvas must exceed slot $slot", canvas > slot)
    }
}
