/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.player

import androidx.compose.runtime.Immutable
import com.skald.data.tts.playback.NarrationState
import com.skald.data.tts.playback.NarrationStatus
import com.skald.presentation.core.Transition
import com.skald.presentation.core.stay

/**
 * The full player's screen state. Playback itself lives in the shared
 * NarrationController (the mini player and notification read it too); this
 * machine names what the *screen* is showing and gates the user's intents.
 * Every state carries the latest [narration] snapshot for rendering.
 */
@Immutable
sealed interface PlayerUiState {
    val narration: NarrationState

    /** No book has been loaded into the player. */
    data class Idle(override val narration: NarrationState) : PlayerUiState

    /** states.md `PreparingVoice`: the engine is warming up, nothing audible yet. */
    data class Preparing(override val narration: NarrationState) : PlayerUiState

    /** states.md `BufferingNext`: audio already played; the next stretch is rendering. */
    data class Buffering(override val narration: NarrationState) : PlayerUiState
    data class Playing(override val narration: NarrationState) : PlayerUiState
    data class Paused(override val narration: NarrationState) : PlayerUiState

    /**
     * states.md `VoiceError`: the chosen voice failed and narration carries on
     * with [fallback]'s stand-in. Play/pause still work; Retry goes back.
     */
    data class VoiceFallback(
        override val narration: NarrationState,
        val fallback: com.skald.data.tts.playback.VoiceFallback
    ) : PlayerUiState
    data class Ended(override val narration: NarrationState) : PlayerUiState
    data class Error(override val narration: NarrationState) : PlayerUiState
}

sealed interface PlayerEvent {
    /** The controller published a new snapshot. */
    data class NarrationChanged(val narration: NarrationState) : PlayerEvent
    data object TogglePlayPause : PlayerEvent
    data class Skip(val forward: Boolean, val intervalMs: Long) : PlayerEvent
    data class SeekTo(val positionMs: Long) : PlayerEvent
    data object NextChapter : PlayerEvent
    data object PreviousChapter : PlayerEvent
    data class SeekToChapter(val chapterIndex: Int) : PlayerEvent
    data object Stop : PlayerEvent
    /** "Retry Kokoro": go back to the voice that failed. */
    data object RetryVoice : PlayerEvent
}

sealed interface PlayerEffect {
    data object TogglePlayPause : PlayerEffect
    data class SeekTo(val positionMs: Long) : PlayerEffect
    data object NextChapter : PlayerEffect
    data object PreviousChapter : PlayerEffect
    data class SeekToChapter(val chapterIndex: Int) : PlayerEffect
    data object Stop : PlayerEffect
    data object RetryVoice : PlayerEffect
}

object PlayerMachine {
    val initial: PlayerUiState = PlayerUiState.Idle(NarrationState())

    fun fromNarration(narration: NarrationState): PlayerUiState = when (narration.status) {
        NarrationStatus.IDLE -> PlayerUiState.Idle(narration)
        // audibleIndex is -1 until the first sentence has really been heard, so
        // it separates warming the voice up from waiting on the next stretch.
        NarrationStatus.PREPARING ->
            if (narration.audibleIndex < 0) PlayerUiState.Preparing(narration)
            else PlayerUiState.Buffering(narration)
        NarrationStatus.PLAYING, NarrationStatus.PAUSED -> {
            val fallback = narration.fallback
            when {
                fallback != null -> PlayerUiState.VoiceFallback(narration, fallback)
                narration.status == NarrationStatus.PLAYING -> PlayerUiState.Playing(narration)
                else -> PlayerUiState.Paused(narration)
            }
        }
        NarrationStatus.ENDED -> PlayerUiState.Ended(narration)
        NarrationStatus.ERROR -> PlayerUiState.Error(narration)
    }

    fun reduce(state: PlayerUiState, event: PlayerEvent): Transition<PlayerUiState, PlayerEffect> {
        val hasBook = state.narration.bookId >= 0
        return when (event) {
            is PlayerEvent.NarrationChanged -> Transition(fromNarration(event.narration))

            // With nothing loaded there is nothing to play, seek or stop.
            PlayerEvent.TogglePlayPause ->
                if (hasBook) Transition(state, listOf(PlayerEffect.TogglePlayPause)) else state.stay()

            is PlayerEvent.Skip -> if (hasBook) {
                val delta = if (event.forward) event.intervalMs else -event.intervalMs
                val target = (state.narration.positionMs + delta)
                    .coerceIn(0L, state.narration.durationMs.coerceAtLeast(0L))
                Transition(state, listOf(PlayerEffect.SeekTo(target)))
            } else {
                state.stay()
            }

            is PlayerEvent.SeekTo ->
                if (hasBook) Transition(state, listOf(PlayerEffect.SeekTo(event.positionMs))) else state.stay()

            PlayerEvent.NextChapter ->
                if (hasBook) Transition(state, listOf(PlayerEffect.NextChapter)) else state.stay()

            PlayerEvent.PreviousChapter ->
                if (hasBook) Transition(state, listOf(PlayerEffect.PreviousChapter)) else state.stay()

            is PlayerEvent.SeekToChapter -> if (hasBook) {
                Transition(state, listOf(PlayerEffect.SeekToChapter(event.chapterIndex)))
            } else {
                state.stay()
            }

            PlayerEvent.Stop -> Transition(state, listOf(PlayerEffect.Stop))

            // Only meaningful while a stand-in voice is speaking.
            PlayerEvent.RetryVoice ->
                if (state is PlayerUiState.VoiceFallback) Transition(state, listOf(PlayerEffect.RetryVoice))
                else state.stay()
        }
    }
}
