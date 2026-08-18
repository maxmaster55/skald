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
import com.skald.data.models.LlmModel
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
import com.skald.data.llm.ComputeDevice
import com.skald.data.llm.LlamaJni
import com.skald.data.llm.computeDevices
import javax.inject.Inject

/** One entry in the deep-scan model picker, built-in or added from the Hub. */
data class DeepScanModelUi(
    val model: LlmModel,
    val installed: Boolean,
    val bytesOnDisk: Long,
    val selected: Boolean
)

data class AiSettingsState(
    val deepScanEnabled: Boolean = false,
    val characterImagesEnabled: Boolean = false,
    val onlineMetadataEnabled: Boolean = true,
    val models: List<DeepScanModelUi> = emptyList(),
    val searchModelInstalled: Boolean = false,
    val searchModelBytes: Long = 0,
    /** Compute devices the native runtime registered; empty when it is missing. */
    val computeDevices: List<ComputeDevice> = emptyList()
) {
    /**
     * The device inference actually runs on.
     *
     * A GPU backend that failed to initialise leaves only CPU registered, and
     * that failure is invisible everywhere else — the app just quietly runs
     * several times slower. Reporting the registered accelerator, or its
     * absence, is the difference between "this phone cannot" and "something is
     * broken".
     */
    val accelerator: ComputeDevice? get() = computeDevices.firstOrNull { it.isAccelerator }

    val runtimeAvailable: Boolean get() = computeDevices.isNotEmpty()

    val selectedModelInstalled: Boolean
        get() = models.firstOrNull { it.selected }?.installed == true
}

/**
 * The models the app can download and the features that depend on them.
 *
 * These used to be scattered — the character model was buried under narration
 * settings, the search model was only offered from inside the search screen, and
 * neither told you how much disk it was using. They are the same kind of thing
 * (an optional on-device model, downloaded on demand, deletable) so they belong
 * on one screen. The deep scan now has a choice of models, and picking one does
 * not download it — install and selection are kept separate so a user can shop
 * before committing half a gigabyte of storage.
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
        preferences.deepScanModelId,
        preferences.characterImages,
        preferences.onlineMetadata,
        refresh
    ) { deepScan, selectedId, characterImages, onlineMetadata, _ ->
        AiSettingsState(
            deepScanEnabled = deepScan,
            characterImagesEnabled = characterImages,
            onlineMetadataEnabled = onlineMetadata,
            models = analyzers.availableModels().map { model ->
                val file = analyzers.modelFileFor(model)
                DeepScanModelUi(
                    model = model,
                    installed = file.exists(),
                    bytesOnDisk = if (file.exists()) file.length() else 0,
                    selected = model.id == selectedId
                )
            },
            computeDevices = LlamaJni.computeDevices(),
            searchModelInstalled = embeddings.isSemanticModelInstalled(),
            searchModelBytes = embeddings.modelFile.takeIf { it.exists() }?.length() ?: 0
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiSettingsState())

    val characterModelDownload = TtsDownloadService.deepScanState
    val searchModelDownload = TtsDownloadService.searchModelState

    fun setOnlineMetadata(enabled: Boolean) = viewModelScope.launch {
        preferences.setOnlineMetadata(enabled)
    }

    fun setCharacterImages(enabled: Boolean) = viewModelScope.launch {
        preferences.setCharacterImages(enabled)
    }

    fun setDeepScan(enabled: Boolean) = viewModelScope.launch {
        preferences.setDeepCharacterScan(enabled)
    }

    fun selectModel(model: LlmModel) {
        analyzers.selectModel(model)
        refreshModels()
    }

    fun deleteModel(model: LlmModel) {
        // A model the user added is removed from the picker entirely; a built-in
        // one only loses its downloaded file, because it is still on offer.
        if (model.userAdded) {
            analyzers.removeCustomModel(model)
        } else {
            analyzers.modelFileFor(model).delete()
        }
        // Leaving the feature switched on with no model behind it would silently
        // do nothing, so turn it off with the model it needs.
        if (model.id == analyzers.selectedLlmModel.id) {
            viewModelScope.launch { preferences.setDeepCharacterScan(false) }
        }
        refreshModels()
    }

    fun deleteSearchModel() {
        embeddings.release()
        embeddings.modelFile.delete()
        refreshModels()
    }

    fun refreshModels() = refresh.update { it + 1 }
}
