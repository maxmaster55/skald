/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.analysis.EmbeddingEngineProvider
import com.skald.data.tts.CharacterAnalyzerProvider
import com.skald.data.tts.TtsPreferences
import com.skald.data.tts.service.TtsDownloadService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AiSettingsState(
    val deepScanEnabled: Boolean = false,
    val characterModelInstalled: Boolean = false,
    val characterModelBytes: Long = 0,
    val searchModelInstalled: Boolean = false,
    val searchModelBytes: Long = 0
)

/**
 * The models the app can download and the features that depend on them.
 *
 * These used to be scattered — the character model was buried under narration
 * settings, the search model was only offered from inside the search screen, and
 * neither told you how much disk it was using. They are the same kind of thing
 * (an optional on-device model, downloaded on demand, deletable) so they belong
 * on one screen.
 */
@HiltViewModel
class AiSettingsModel @Inject constructor(
    private val preferences: TtsPreferences,
    private val analyzers: CharacterAnalyzerProvider,
    private val embeddings: EmbeddingEngineProvider
) : ViewModel() {

    /** Bumped after an install or delete, since the filesystem cannot be observed. */
    private val refresh = MutableStateFlow(0)

    val state: StateFlow<AiSettingsState> = combine(
        preferences.deepCharacterScan,
        refresh
    ) { deepScan, _ ->
        AiSettingsState(
            deepScanEnabled = deepScan,
            characterModelInstalled = analyzers.isDeepScanModelInstalled(),
            characterModelBytes = analyzers.modelFile.takeIf { it.exists() }?.length() ?: 0,
            searchModelInstalled = embeddings.isSemanticModelInstalled(),
            searchModelBytes = embeddings.modelFile.takeIf { it.exists() }?.length() ?: 0
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiSettingsState())

    val characterModelDownload = TtsDownloadService.deepScanState
    val searchModelDownload = TtsDownloadService.searchModelState

    fun setDeepScan(enabled: Boolean) = viewModelScope.launch {
        preferences.setDeepCharacterScan(enabled)
    }

    fun deleteCharacterModel() {
        analyzers.modelFile.delete()
        // Leaving the feature switched on with no model behind it would silently
        // do nothing, so turn it off with the model it needs.
        viewModelScope.launch { preferences.setDeepCharacterScan(false) }
        refreshModels()
    }

    fun deleteSearchModel() {
        embeddings.release()
        embeddings.modelFile.delete()
        refreshModels()
    }

    fun refreshModels() = refresh.update { it + 1 }
}
