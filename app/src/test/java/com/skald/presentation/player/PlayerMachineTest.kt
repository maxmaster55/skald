/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.player

import com.skald.data.tts.playback.NarrationState
import com.skald.data.tts.playback.NarrationStatus
import com.skald.data.tts.playback.VoiceFallback
import com.skald.domain.tts.TtsEngineId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerMachineTest {

    private val book = NarrationState(bookId = 7, positionMs = 10_000L, durationMs = 60_000L)
    private val playing = PlayerUiState.Playing(book.copy(status = NarrationStatus.PLAYING))
    private val idle = PlayerMachine.initial

    @Test
    fun `every narration status maps to its own state`() {
        val expected = mapOf(
            NarrationStatus.IDLE to PlayerUiState.Idle::class,
            NarrationStatus.PREPARING to PlayerUiState.Preparing::class,
            NarrationStatus.PLAYING to PlayerUiState.Playing::class,
            NarrationStatus.PAUSED to PlayerUiState.Paused::class,
            NarrationStatus.ENDED to PlayerUiState.Ended::class,
            NarrationStatus.ERROR to PlayerUiState.Error::class
        )
        NarrationStatus.entries.forEach { status ->
            val narration = book.copy(status = status)
            val t = PlayerMachine.reduce(idle, PlayerEvent.NarrationChanged(narration))
            assertEquals(expected.getValue(status), t.state::class)
            assertEquals(narration, t.state.narration)
            assertTrue(t.effects.isEmpty())
        }
    }

    @Test
    fun `intents with a book become controller effects`() {
        assertEquals(listOf(PlayerEffect.TogglePlayPause), PlayerMachine.reduce(playing, PlayerEvent.TogglePlayPause).effects)
        assertEquals(listOf(PlayerEffect.NextChapter), PlayerMachine.reduce(playing, PlayerEvent.NextChapter).effects)
        assertEquals(listOf(PlayerEffect.PreviousChapter), PlayerMachine.reduce(playing, PlayerEvent.PreviousChapter).effects)
        assertEquals(listOf(PlayerEffect.SeekToChapter(2)), PlayerMachine.reduce(playing, PlayerEvent.SeekToChapter(2)).effects)
        assertEquals(listOf(PlayerEffect.SeekTo(5L)), PlayerMachine.reduce(playing, PlayerEvent.SeekTo(5L)).effects)
    }

    @Test
    fun `skip is clamped to the book`() {
        assertEquals(
            listOf(PlayerEffect.SeekTo(25_000L)),
            PlayerMachine.reduce(playing, PlayerEvent.Skip(forward = true, intervalMs = 15_000L)).effects
        )
        assertEquals(
            listOf(PlayerEffect.SeekTo(0L)),
            PlayerMachine.reduce(playing, PlayerEvent.Skip(forward = false, intervalMs = 30_000L)).effects
        )
        assertEquals(
            listOf(PlayerEffect.SeekTo(60_000L)),
            PlayerMachine.reduce(playing, PlayerEvent.Skip(forward = true, intervalMs = 90_000L)).effects
        )
    }

    @Test
    fun `without a book only stop gets through`() {
        listOf(
            PlayerEvent.TogglePlayPause,
            PlayerEvent.NextChapter,
            PlayerEvent.PreviousChapter,
            PlayerEvent.SeekTo(1L),
            PlayerEvent.SeekToChapter(1),
            PlayerEvent.Skip(true, 1000L)
        ).forEach { assertTrue(PlayerMachine.reduce(idle, it).effects.isEmpty()) }
        assertEquals(listOf(PlayerEffect.Stop), PlayerMachine.reduce(idle, PlayerEvent.Stop).effects)
    }

    @Test
    fun `invariant - intents never change the screen state`() {
        listOf(PlayerEvent.TogglePlayPause, PlayerEvent.Stop, PlayerEvent.NextChapter).forEach {
            assertEquals(playing, PlayerMachine.reduce(playing, it).state)
        }
    }

    private val kokoroDied = VoiceFallback(TtsEngineId.KOKORO, TtsEngineId.SYSTEM, "OOM in synth")

    @Test
    fun `preparing before anything was heard is the voice warming up`() {
        val t = PlayerMachine.reduce(playing, PlayerEvent.NarrationChanged(book.copy(status = NarrationStatus.PREPARING)))
        assertEquals(PlayerUiState.Preparing::class, t.state::class)
    }

    @Test
    fun `preparing after audio was heard is buffering the next stretch`() {
        val narration = book.copy(status = NarrationStatus.PREPARING, audibleIndex = 40)
        val t = PlayerMachine.reduce(playing, PlayerEvent.NarrationChanged(narration))
        assertEquals(PlayerUiState.Buffering(narration), t.state)
        assertTrue(t.effects.isEmpty())
    }

    @Test
    fun `a stand-in voice playing or paused is the voice fallback state`() {
        listOf(NarrationStatus.PLAYING, NarrationStatus.PAUSED).forEach { status ->
            val narration = book.copy(status = status, fallback = kokoroDied)
            val t = PlayerMachine.reduce(playing, PlayerEvent.NarrationChanged(narration))
            assertEquals(PlayerUiState.VoiceFallback(narration, kokoroDied), t.state)
        }
    }

    @Test
    fun `back on the chosen voice the fallback state ends`() {
        val fallback = PlayerUiState.VoiceFallback(book.copy(status = NarrationStatus.PLAYING, fallback = kokoroDied), kokoroDied)
        val t = PlayerMachine.reduce(fallback, PlayerEvent.NarrationChanged(book.copy(status = NarrationStatus.PLAYING)))
        assertEquals(PlayerUiState.Playing::class, t.state::class)
    }

    @Test
    fun `retry voice only acts while a stand-in is speaking`() {
        val fallback = PlayerUiState.VoiceFallback(book.copy(status = NarrationStatus.PLAYING, fallback = kokoroDied), kokoroDied)
        assertEquals(listOf(PlayerEffect.RetryVoice), PlayerMachine.reduce(fallback, PlayerEvent.RetryVoice).effects)
        assertTrue(PlayerMachine.reduce(playing, PlayerEvent.RetryVoice).effects.isEmpty())
        assertTrue(PlayerMachine.reduce(idle, PlayerEvent.RetryVoice).effects.isEmpty())
    }

    @Test
    fun `play pause still works on the stand-in voice`() {
        val fallback = PlayerUiState.VoiceFallback(book.copy(status = NarrationStatus.PLAYING, fallback = kokoroDied), kokoroDied)
        assertEquals(listOf(PlayerEffect.TogglePlayPause), PlayerMachine.reduce(fallback, PlayerEvent.TogglePlayPause).effects)
    }
}
