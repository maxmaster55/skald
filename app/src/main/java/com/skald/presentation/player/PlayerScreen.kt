/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.player

import com.skald.ui.player.PlayerNothingPlaying
import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.presentation.navigator.Screen
import com.skald.ui.navigator.LocalNavigator
import com.skald.ui.player.PlayerContent
import kotlinx.parcelize.Parcelize

/** The full-screen player for whatever is currently being narrated. */
@Parcelize
data object PlayerScreen : Screen, Parcelable {

    @Composable
    override fun Content() {
        val screenModel = hiltViewModel<PlayerModel>()
        val navigator = LocalNavigator.current

        val state = screenModel.uiState.collectAsStateWithLifecycle()
        val cast = screenModel.cast.collectAsStateWithLifecycle()
        val engineId = screenModel.engineId.collectAsStateWithLifecycle()
        val installedVoices = screenModel.installedVoices.collectAsStateWithLifecycle()

        val skipMs = screenModel.skipIntervalSeconds.collectAsStateWithLifecycle().value * 1000L

        val content: @Composable (PlayerUiState) -> Unit = { ui ->
            PlayerContent(
                phase = ui,
                cast = cast.value,
                engineId = engineId.value,
                installedVoices = installedVoices.value,
                onEngineChange = screenModel::setEngine,
                onTogglePlayPause = { screenModel.onEvent(PlayerEvent.TogglePlayPause) },
                onPreviousChapter = { screenModel.onEvent(PlayerEvent.PreviousChapter) },
                onNextChapter = { screenModel.onEvent(PlayerEvent.NextChapter) },
                onSkipBackward = { screenModel.onEvent(PlayerEvent.Skip(forward = false, intervalMs = skipMs)) },
                onSkipForward = { screenModel.onEvent(PlayerEvent.Skip(forward = true, intervalMs = skipMs)) },
                onSeekToChapter = { screenModel.onEvent(PlayerEvent.SeekToChapter(it)) },
                onSeek = { screenModel.onEvent(PlayerEvent.SeekTo(it)) },
                onSpeedChange = screenModel::setSpeed,
                onSetSleepTimer = screenModel::setSleepTimer,
                onAssignVoice = screenModel::assignVoice,
                onStop = {
                    screenModel.onEvent(PlayerEvent.Stop)
                    navigator.pop()
                },
                onBack = { navigator.pop() },
                onRetryVoice = { screenModel.onEvent(PlayerEvent.RetryVoice) }
            )
        }

        when (val ui = state.value) {
            // Idle with no book: the controls would act on nothing.
            is PlayerUiState.Idle -> if (ui.narration.bookId < 0) {
                PlayerNothingPlaying(onBack = { navigator.pop() })
            } else {
                content(ui)
            }

            is PlayerUiState.Preparing,
            is PlayerUiState.Buffering,
            is PlayerUiState.VoiceFallback,
            is PlayerUiState.Playing,
            is PlayerUiState.Paused,
            is PlayerUiState.Ended,
            // Error keeps the full player: the status zone explains, Details holds the raw text.
            is PlayerUiState.Error -> content(ui)
        }
    }
}
