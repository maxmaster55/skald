/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.reader

import com.skald.core.ui.UIText
import com.skald.presentation.reader.ReaderLoadEvent.Failed
import com.skald.presentation.reader.ReaderLoadEvent.Finished
import com.skald.presentation.reader.ReaderLoadEvent.Open
import com.skald.presentation.reader.ReaderLoadEvent.Positioned
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderMachineTest {

    private val err = UIText.StringValue("bad epub")
    private val all = listOf(ReaderPhase.Loading, ReaderPhase.Reading, ReaderPhase.Empty, ReaderPhase.Error(err))

    private fun step(phase: ReaderPhase, event: ReaderLoadEvent) = ReaderMachine.reduce(phase, event)

    @Test
    fun `open always restarts loading`() {
        all.forEach { assertEquals(ReaderPhase.Loading, step(it, Open).state) }
    }

    @Test
    fun `positioned moves loading to reading and is idempotent`() {
        assertEquals(ReaderPhase.Reading, step(ReaderPhase.Loading, Positioned).state)
        assertEquals(ReaderPhase.Reading, step(ReaderPhase.Reading, Positioned).state)
    }

    @Test
    fun `positioned cannot revive a dead book`() {
        assertEquals(ReaderPhase.Empty, step(ReaderPhase.Empty, Positioned).state)
        assertEquals(ReaderPhase.Error(err), step(ReaderPhase.Error(err), Positioned).state)
    }

    @Test
    fun `finished with no text while loading is empty and shows bars`() {
        val t = step(ReaderPhase.Loading, Finished(receivedAny = false))
        assertEquals(ReaderPhase.Empty, t.state)
        assertEquals(listOf(ReaderLoadEffect.ShowSystemBars), t.effects)
    }

    @Test
    fun `finished with text changes nothing`() {
        all.forEach {
            val t = step(it, Finished(receivedAny = true))
            assertEquals(it, t.state)
            assertTrue(t.effects.isEmpty())
        }
    }

    @Test
    fun `failure while loading or reading is an error with bars shown`() {
        listOf(ReaderPhase.Loading, ReaderPhase.Reading).forEach {
            val t = step(it, Failed(err))
            assertEquals(ReaderPhase.Error(err), t.state)
            assertEquals(listOf(ReaderLoadEffect.ShowSystemBars), t.effects)
        }
    }

    @Test
    fun `a second failure keeps the first error`() {
        val other = UIText.StringValue("later")
        assertEquals(ReaderPhase.Error(err), step(ReaderPhase.Error(err), Failed(other)).state)
        assertEquals(ReaderPhase.Empty, step(ReaderPhase.Empty, Failed(other)).state)
    }

    @Test
    fun `invariant - progress is only tracked while reading`() {
        all.forEach { assertEquals(it == ReaderPhase.Reading, it.isReading) }
        assertTrue(ReaderPhase.Loading.isLoading)
    }
}
