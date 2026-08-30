/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.tts.TtsEngineProvider
import com.skald.data.tts.TtsPreferences
import com.skald.data.tts.playback.CastMember
import com.skald.data.tts.playback.NarrationController
import com.skald.data.tts.playback.NarrationState
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import com.skald.domain.tts.narration.ToneAnalysisScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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
    private val controller: NarrationController,
    private val ttsPreferences: TtsPreferences,
    private val engines: TtsEngineProvider
) : ViewModel() {

    val state: StateFlow<NarrationState> = controller.state
    val cast: StateFlow<List<CastMember>> = controller.cast
    val skipIntervalSeconds: StateFlow<Int> = ttsPreferences.skipIntervalSeconds
        .stateIn(viewModelScope, SharingStarted.Eagerly, 10)

    /** The voice in use, so the picker can tick it. */
    val engineId: StateFlow<TtsEngineId> = ttsPreferences.engineId
        .stateIn(viewModelScope, SharingStarted.Eagerly, TtsEngineId.SYSTEM)
    val toneEnabled: StateFlow<Boolean> = ttsPreferences.toneNarration
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)
    val toneScope: StateFlow<ToneAnalysisScope> = ttsPreferences.toneAnalysisScope
        .stateIn(viewModelScope, SharingStarted.Eagerly, ToneAnalysisScope.CHAPTER_BUFFER)
    val toneBufferChapters: StateFlow<Int> = ttsPreferences.toneBufferChapters
        .stateIn(viewModelScope, SharingStarted.Eagerly, 2)

    /**
     * Only voices whose model is on the device. Offering one that still needs a
     * 150 MB download would make the picker a download prompt in disguise —
     * that job belongs to the AI settings screen, which can show progress.
     *
     * A cached flow rather than a getter: `isInstalled` stats a marker file per
     * engine, and the player screen read this during composition — so playback,
     * which recomposes on every position tick, was doing a handful of blocking
     * `File.exists()` calls a second on the main thread, and handing back a new
     * list identity each time so nothing downstream could ever skip. Computed
     * once off-main; the set of installed models does not change while the
     * player is open except by a download finishing, which this screen cannot
     * start anyway.
     */
    val installedVoices: StateFlow<List<TtsModel>> = flow {
        emit(engines.available.filter { engines.isInstalled(it.engineId) })
    }.flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Switches the active narrator and resumes at the current book position. */
    fun setEngine(id: TtsEngineId) {
        controller.switchEngine(id)
    }
    fun setToneEnabled(enabled: Boolean) = viewModelScope.launch { ttsPreferences.setToneNarration(enabled) }
    fun setToneScope(scope: ToneAnalysisScope) = viewModelScope.launch { ttsPreferences.setToneAnalysisScope(scope) }
    fun setToneBufferChapters(count: Int) = viewModelScope.launch { ttsPreferences.setToneBufferChapters(count) }

    fun togglePlayPause() = controller.togglePlayPause()
    fun nextChapter() = controller.nextChapter()
    fun previousChapter() = controller.previousChapter()
    fun seekToChapter(chapterIndex: Int) = controller.seekToChapter(chapterIndex)
    fun seekToMs(positionMs: Long) = controller.seekToMs(positionMs)
    fun setSpeed(speed: Float) = controller.setSpeed(speed)
    fun setSleepTimer(minutes: Int) = controller.setSleepTimer(minutes)
    fun assignVoice(name: String, voiceId: Int) = controller.assignVoice(name, voiceId)
    fun stop() = controller.stop()

    /** Skip forward/backward by the user's configured interval, clamped to the book's bounds. */
    fun skip(forward: Boolean) {
        val deltaMs = skipIntervalSeconds.value * 1000L
        val current = state.value
        val target = (current.positionMs + if (forward) deltaMs else -deltaMs)
            .coerceIn(0L, current.durationMs.coerceAtLeast(0L))
        controller.seekToMs(target)
    }
}
