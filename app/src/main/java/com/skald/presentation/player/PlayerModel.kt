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
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    /** The screen's state machine, stepped by every controller snapshot. */
    private val _uiState = MutableStateFlow(PlayerMachine.fromNarration(controller.state.value))
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            controller.state.collect { onEvent(PlayerEvent.NarrationChanged(it)) }
        }
    }

    fun onEvent(event: PlayerEvent) {
        val transition = PlayerMachine.reduce(_uiState.value, event)
        _uiState.value = transition.state
        transition.effects.forEach { effect ->
            when (effect) {
                PlayerEffect.TogglePlayPause -> controller.togglePlayPause()
                is PlayerEffect.SeekTo -> controller.seekToMs(effect.positionMs)
                PlayerEffect.NextChapter -> controller.nextChapter()
                PlayerEffect.PreviousChapter -> controller.previousChapter()
                is PlayerEffect.SeekToChapter -> controller.seekToChapter(effect.chapterIndex)
                PlayerEffect.Stop -> controller.stop()
                PlayerEffect.RetryVoice -> controller.retryVoice()
            }
        }
    }
    val cast: StateFlow<List<CastMember>> = controller.cast
    val skipIntervalSeconds: StateFlow<Int> = ttsPreferences.skipIntervalSeconds
        .stateIn(viewModelScope, SharingStarted.Eagerly, 10)

    /** The voice in use, so the picker can tick it. */
    val engineId: StateFlow<TtsEngineId> = ttsPreferences.engineId
        .stateIn(viewModelScope, SharingStarted.Eagerly, TtsEngineId.SYSTEM)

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

    /**
     * Records the voice for the next narration to start with.
     *
     * ponytail: persist-only — the engine is bound into the NarrationPlayer at
     * `NarrationSession.start()`, so there is no hot-swap without rebuilding
     * the player and re-priming the cast registry mid-sentence. The picker says
     * so rather than pretending; make it live if switching mid-book is worth
     * that surgery.
     */
    fun setEngine(id: TtsEngineId) {
        viewModelScope.launch { ttsPreferences.setEngine(id) }
    }

    fun setSpeed(speed: Float) = controller.setSpeed(speed)
    fun setSleepTimer(minutes: Int) = controller.setSleepTimer(minutes)
    fun assignVoice(name: String, voiceId: Int) = controller.assignVoice(name, voiceId)
}
