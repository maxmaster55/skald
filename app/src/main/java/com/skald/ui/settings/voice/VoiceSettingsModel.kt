/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.voice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.tts.CharacterAnalyzerProvider
import com.skald.data.tts.TtsEngineProvider
import com.skald.data.tts.TtsModelInstaller
import com.skald.data.tts.TtsPreferences
import com.skald.data.tts.playback.VoicePreviewPlayer
import com.skald.data.tts.service.ModelDownloadService
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import com.skald.domain.tts.TtsVoice
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One row in the narration-model list. */
data class TtsModelRow(
    val model: TtsModel,
    val installed: Boolean,
    val selected: Boolean
)

data class VoiceSettingsState(
    val models: List<TtsModelRow> = emptyList(),
    val voices: List<TtsVoice> = emptyList(),
    val selectedVoiceId: Int = 0,
    val speed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val sleepTimerMinutes: Int = 0,
    val characterVoices: Boolean = false,
    val deepScan: Boolean = false,
    val deepScanModelInstalled: Boolean = false,
    /** True while the selected engine's weights are being loaded into memory. */
    val loadingVoices: Boolean = false,
    /** "cpu" or "nnapi" — the ONNX Runtime execution provider for synthesis. */
    val ttsProvider: String = "cpu",
    /** How many seconds to skip with rewind/fast-forward controls. */
    val skipIntervalSeconds: Int = 10
)

@HiltViewModel
class VoiceSettingsModel @Inject constructor(
    private val engines: TtsEngineProvider,
    private val installer: TtsModelInstaller,
    private val preferences: TtsPreferences,
    private val analyzers: CharacterAnalyzerProvider,
    private val previewPlayer: VoicePreviewPlayer
) : ViewModel() {

    private val refresh = MutableStateFlow(0)
    private val local = MutableStateFlow(VoiceSettingsState())

    /**
     * Combines stored preferences with what is actually on disk. [refresh] is
     * bumped after an install or delete, since the filesystem cannot be observed.
     */
    val state: StateFlow<VoiceSettingsState> = combine(
        preferences.engineId,
        preferences.voiceId,
        preferences.speed,
        combine(
            preferences.sleepTimerMinutes,
            preferences.characterVoices,
            preferences.deepCharacterScan
        ) { sleep, chars, deep -> Triple(sleep, chars, deep) },
        combine(refresh, local) { _, localState -> localState }
    ) { engineId, voiceId, speed, sleepCharsDeep, localState ->
        val (sleepTimer, characterVoices, deepScan) = sleepCharsDeep
        localState.copy(
            models = engines.available.map { model ->
                TtsModelRow(
                    model = model,
                    installed = engines.isInstalled(model.engineId),
                    selected = model.engineId == engineId
                )
            },
            selectedVoiceId = voiceId,
            speed = speed,
            sleepTimerMinutes = sleepTimer,
            characterVoices = characterVoices,
            deepScan = deepScan,
            deepScanModelInstalled = analyzers.isDeepScanModelInstalled(),
            ttsProvider = ttsProviderValue,
            pitch = pitchValue,
            skipIntervalSeconds = skipIntervalSecondsValue
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VoiceSettingsState())

    /** Progress of any running download, mirrored from the foreground service. */
    val download = ModelDownloadService.state

    /** The voice currently playing a sample in the picker, or null when idle. */
    val previewingVoiceId: StateFlow<Int?> = previewPlayer.playingVoiceId

    /** Play a short sample of [voiceId] on the currently selected engine. */
    fun previewVoice(voiceId: Int, sampleText: String) {
        val engineId = state.value.models.firstOrNull { it.selected }?.model?.engineId ?: return
        previewPlayer.preview(engineId, voiceId, sampleText)
    }

    fun stopPreview() = previewPlayer.stop()

    /** Progress of the deep-scan model download. */
    val deepScanDownload = ModelDownloadService.deepScanState

    fun selectEngine(id: TtsEngineId) = viewModelScope.launch {
        preferences.setEngine(id)
        loadVoices(id)
    }

    /**
     * Read separately rather than added to the combine above, which is already at
     * its five-flow ceiling.
     */
    @Volatile
    private var ttsProviderValue: String = "cpu"

    /** Same reasoning as [ttsProviderValue] — kept off the five-flow combine. */
    @Volatile
    private var pitchValue: Float = 1.0f

    @Volatile
    private var skipIntervalSecondsValue: Int = 10

    init {
        viewModelScope.launch {
            preferences.ttsProvider.collect {
                ttsProviderValue = it
                refresh.update { n -> n + 1 }
            }
        }
        viewModelScope.launch {
            preferences.pitch.collect {
                pitchValue = it
                refresh.update { n -> n + 1 }
            }
        }
        viewModelScope.launch {
            preferences.skipIntervalSeconds.collect {
                skipIntervalSecondsValue = it
                refresh.update { n -> n + 1 }
            }
        }
    }

    fun setTtsProvider(provider: String) = viewModelScope.launch {
        preferences.setTtsProvider(provider)
        // The provider is fixed when the ONNX session is created, so the loaded
        // engine has to be dropped for the change to take effect. An engine
        // narration or a generation still holds keeps its session and picks
        // the new provider up on its next load.
        engines.evict(preferences.engineId.first())
        refresh.update { it + 1 }
    }

    fun setVoice(id: Int) = viewModelScope.launch { preferences.setVoice(id) }

    fun setSpeed(value: Float) = viewModelScope.launch { preferences.setSpeed(value) }

    fun setPitch(value: Float) = viewModelScope.launch { preferences.setPitch(value) }

    fun setSkipIntervalSeconds(seconds: Int) = viewModelScope.launch {
        preferences.setSkipIntervalSeconds(seconds)
    }

    fun setSleepTimer(minutes: Int) = viewModelScope.launch {
        preferences.setSleepTimerMinutes(minutes)
    }

    fun setCharacterVoices(enabled: Boolean) = viewModelScope.launch {
        preferences.setCharacterVoices(enabled)
    }

    fun setDeepScan(enabled: Boolean) = viewModelScope.launch {
        preferences.setDeepCharacterScan(enabled)
    }

    fun refreshDeepScanModel() = refresh.update { it + 1 }

    fun deleteModel(id: TtsEngineId) = viewModelScope.launch {
        val engine = engines.engine(id)
        // A held engine keeps its weights in memory until its holder lets go;
        // the files can still go, and the next load reports it uninstalled.
        engines.evict(id)
        installer.uninstall(engine.model)
        local.update { it.copy(voices = emptyList()) }
        refresh.update { it + 1 }
    }

    /** Called after a download finishes so the list stops showing "Download". */
    fun onInstallFinished() {
        refresh.update { it + 1 }
    }

    /**
     * Voices live inside the model files, so listing them means loading the
     * engine — a few seconds and a few hundred megabytes. Done only on demand.
     */
    fun loadVoices(id: TtsEngineId) = viewModelScope.launch {
        if (!engines.isInstalled(id)) {
            local.update { it.copy(voices = emptyList()) }
            return@launch
        }
        local.update { it.copy(loadingVoices = true) }
        val voices = engines.acquire(id).getOrNull()
            ?.let { lease -> try { lease.engine.voices() } finally { lease.close() } }
            .orEmpty()
        local.update { it.copy(voices = voices, loadingVoices = false) }
    }

    override fun onCleared() {
        previewPlayer.stop()
    }
}
