/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts

import com.skald.domain.tts.TtsEngineLifecycle.reduce
import org.junit.Assert.assertEquals
import org.junit.Test

class TtsEngineLifecycleTest {

    private fun leased(vararg ids: Long) = EngineSlot.Leased(ids.toSet())

    @Test
    fun `first acquire loads, later acquires join`() {
        assertEquals(
            EngineStep(EngineSlot.Loading(1), listOf(EngineEffect.Load)),
            reduce(EngineSlot.Unloaded, EngineEvent.Acquire(1))
        )
        assertEquals(EngineStep(leased(1)), reduce(EngineSlot.Loading(1), EngineEvent.LoadSucceeded(1)))
        assertEquals(EngineStep(leased(1, 2)), reduce(leased(1), EngineEvent.Acquire(2)))
        assertEquals(EngineStep(leased(3)), reduce(EngineSlot.Idle, EngineEvent.Acquire(3)))
    }

    @Test
    fun `failed load leaves it unloaded`() {
        assertEquals(EngineStep(EngineSlot.Unloaded), reduce(EngineSlot.Loading(1), EngineEvent.LoadFailed(1)))
    }

    @Test
    fun `generation finishing does not free an engine paused narration holds`() {
        // narration = lease 1, generation = lease 2
        val step = reduce(leased(1, 2), EngineEvent.Release(2, freeIfIdle = true))
        assertEquals(EngineStep(leased(1)), step)
    }

    @Test
    fun `last lease frees only when asked`() {
        assertEquals(
            EngineStep(EngineSlot.Unloaded, listOf(EngineEffect.Free)),
            reduce(leased(2), EngineEvent.Release(2, freeIfIdle = true))
        )
        assertEquals(EngineStep(EngineSlot.Idle), reduce(leased(1), EngineEvent.Release(1, freeIfIdle = false)))
    }

    @Test
    fun `releasing an unknown or stale lease is a no-op`() {
        assertEquals(EngineStep(leased(1)), reduce(leased(1), EngineEvent.Release(9, freeIfIdle = true)))
        assertEquals(EngineStep(EngineSlot.Unloaded), reduce(EngineSlot.Unloaded, EngineEvent.Release(1, true)))
    }

    @Test
    fun `evict frees only an idle engine`() {
        assertEquals(EngineStep(EngineSlot.Unloaded, listOf(EngineEffect.Free)), reduce(EngineSlot.Idle, EngineEvent.Evict))
        assertEquals(EngineStep(leased(1)), reduce(leased(1), EngineEvent.Evict))
    }

    @Test
    fun `probe never runs on a leased engine`() {
        assertEquals(EngineStep(leased(1)), reduce(leased(1), EngineEvent.ProbeStarted))
        assertEquals(
            EngineStep(EngineSlot.Probing, listOf(EngineEffect.Free)),
            reduce(EngineSlot.Idle, EngineEvent.ProbeStarted)
        )
        assertEquals(EngineStep(EngineSlot.Unloaded), reduce(EngineSlot.Probing, EngineEvent.ProbeFinished))
        assertEquals(EngineStep(EngineSlot.Probing), reduce(EngineSlot.Probing, EngineEvent.Acquire(4)))
    }
}
