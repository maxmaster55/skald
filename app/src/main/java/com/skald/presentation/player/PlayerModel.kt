/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.player

import androidx.lifecycle.ViewModel
import com.skald.data.tts.playback.CastMember
import com.skald.data.tts.playback.NarrationController
import com.skald.data.tts.playback.NarrationState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/**
 * The full player's view model.
 *
 * Deliberately thin, and deliberately reading the *same* controller the mini
 * player and the notification use. There is one playback system; this screen is
 * another window onto it, not a second one.
 */
@HiltViewModel
class PlayerModel @Inject constructor(
    private val controller: NarrationController
) : ViewModel() {

    val state: StateFlow<NarrationState> = controller.state
    val cast: StateFlow<List<CastMember>> = controller.cast

    fun togglePlayPause() = controller.togglePlayPause()
    fun nextChapter() = controller.nextChapter()
    fun previousChapter() = controller.previousChapter()
    fun seekToChapter(chapterIndex: Int) = controller.seekToChapter(chapterIndex)
    fun seekToMs(positionMs: Long) = controller.seekToMs(positionMs)
    fun setSpeed(speed: Float) = controller.setSpeed(speed)
    fun setSleepTimer(minutes: Int) = controller.setSleepTimer(minutes)
    fun assignVoice(name: String, voiceId: Int) = controller.assignVoice(name, voiceId)
    fun stop() = controller.stop()
}
