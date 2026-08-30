/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.player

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

        val state = screenModel.state.collectAsStateWithLifecycle()
        val cast = screenModel.cast.collectAsStateWithLifecycle()
        val engineId = screenModel.engineId.collectAsStateWithLifecycle()
        val installedVoices = screenModel.installedVoices.collectAsStateWithLifecycle()
        val toneEnabled = screenModel.toneEnabled.collectAsStateWithLifecycle()
        val toneScope = screenModel.toneScope.collectAsStateWithLifecycle()
        val toneBufferChapters = screenModel.toneBufferChapters.collectAsStateWithLifecycle()

        PlayerContent(
            state = state.value,
            cast = cast.value,
            engineId = engineId.value,
            installedVoices = installedVoices.value,
            toneEnabled = toneEnabled.value,
            toneScope = toneScope.value,
            toneBufferChapters = toneBufferChapters.value,
            onEngineChange = screenModel::setEngine,
            onToneEnabledChange = screenModel::setToneEnabled,
            onToneScopeChange = screenModel::setToneScope,
            onToneBufferChaptersChange = screenModel::setToneBufferChapters,
            onTogglePlayPause = screenModel::togglePlayPause,
            onPreviousChapter = screenModel::previousChapter,
            onNextChapter = screenModel::nextChapter,
            onSkipBackward = { screenModel.skip(forward = false) },
            onSkipForward = { screenModel.skip(forward = true) },
            onSeekToChapter = screenModel::seekToChapter,
            onSeek = screenModel::seekToMs,
            onSpeedChange = screenModel::setSpeed,
            onSetSleepTimer = screenModel::setSleepTimer,
            onAssignVoice = screenModel::assignVoice,
            onStop = {
                screenModel.stop()
                navigator.pop()
            },
            onBack = { navigator.pop() }
        )
    }
}
