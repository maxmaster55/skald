/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import com.skald.domain.tts.EngineSlot
import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import com.skald.domain.tts.TtsRequest
import com.skald.domain.tts.TtsVoice
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TtsEngineLeasesTest {

    private class FakeEngine(id: TtsEngineId) : TtsEngine() {
        var loads = 0
        var frees = 0
        override val model = TtsModel(id, "$id", "", "$id", "", 0, 0, "", 0.1f)
        override val sampleRate = 22_050
        override fun voices() = emptyList<TtsVoice>()

        override suspend fun synthesize(request: TtsRequest, onAudio: (FloatArray) -> Boolean): Result<Unit> =
            if (isReady) Result.success(Unit).also { onAudio(FloatArray(10)) }
            else Result.failure(IllegalStateException("not loaded"))

        override suspend fun onLoad(modelDir: File): Result<Unit> = Result.success(Unit).also { loads++ }
        override suspend fun onRelease() {
            frees++
        }
    }

    private val fakes = TtsEngineId.entries.associateWith(::FakeEngine)
    private val leases = TtsEngineLeases(engineFor = fakes::getValue) { it.load(File("unused")) }
    private val kokoro = fakes.getValue(TtsEngineId.KOKORO)

    @Test
    fun `generation finishing while narration is paused leaves narration able to resume`() = runBlocking {
        val narration = leases.acquire(TtsEngineId.KOKORO).getOrThrow()
        // narration pauses; a generation run starts on the same engine
        val generation = leases.acquire(TtsEngineId.KOKORO).getOrThrow()
        assertEquals(1, kokoro.loads)
        generation.close(freeIfIdle = true)

        assertTrue(kokoro.isReady)
        assertTrue(narration.engine.synthesize(TtsRequest("resume", 0)) { true }.isSuccess)
        narration.close()
        assertEquals(0, kokoro.frees)
        assertEquals(EngineSlot.Idle, leases.slot(TtsEngineId.KOKORO))
    }

    @Test
    fun `background job alone frees the engine when done`() = runBlocking {
        leases.acquire(TtsEngineId.KOKORO).getOrThrow().close(freeIfIdle = true)
        assertEquals(1, kokoro.frees)
        assertFalse(kokoro.isReady)
    }

    @Test
    fun `switching engine frees the idle one but never a leased one`() = runBlocking {
        leases.acquire(TtsEngineId.KOKORO).getOrThrow().close()
        val piper = leases.acquire(TtsEngineId.PIPER).getOrThrow()
        assertEquals(1, kokoro.frees)

        val held = leases.acquire(TtsEngineId.KOKORO).getOrThrow()
        assertTrue(piper.engine.isReady)
        assertEquals(0, fakes.getValue(TtsEngineId.PIPER).frees)
        // piper is no longer the current engine, so its last lease frees it
        piper.close()
        assertEquals(1, fakes.getValue(TtsEngineId.PIPER).frees)
        held.close()
    }

    @Test
    fun `evict and probe leave a leased engine alone`() = runBlocking {
        val held = leases.acquire(TtsEngineId.KOKORO).getOrThrow()
        assertFalse(leases.evict(TtsEngineId.KOKORO))
        assertNull(leases.probe(TtsEngineId.KOKORO) { error("must not run") })
        assertTrue(kokoro.isReady)

        held.close()
        assertEquals(42, leases.probe(TtsEngineId.KOKORO) { it.load(File("x")); 42 })
        assertFalse(kokoro.isReady)
        assertEquals(EngineSlot.Unloaded, leases.slot(TtsEngineId.KOKORO))
    }

    @Test
    fun `closing a lease twice does not drop someone else's`() = runBlocking {
        val a = leases.acquire(TtsEngineId.KOKORO).getOrThrow()
        val b = leases.acquire(TtsEngineId.KOKORO).getOrThrow()
        a.close(freeIfIdle = true)
        a.close(freeIfIdle = true)
        assertTrue(kokoro.isReady)
        b.close()
    }
}
