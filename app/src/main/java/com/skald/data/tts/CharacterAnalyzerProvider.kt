/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import android.app.Application
import com.skald.core.log.logD
import com.skald.data.llm.LlamaJni
import com.skald.domain.tts.narration.analysis.CharacterAnalyzer
import com.skald.domain.tts.narration.analysis.HeuristicCharacterAnalyzer
import com.skald.domain.tts.narration.analysis.LlamaCharacterAnalyzer
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Chooses which [CharacterAnalyzer] to use and locates the deep-scan model.
 *
 * The heuristic is always available; the LLM is offered only once its model has
 * been downloaded. Keeping the choice here means the session just asks for "the
 * best available analyzer" and never touches llama.cpp or file paths.
 */
@Singleton
class CharacterAnalyzerProvider @Inject constructor(
    private val application: Application,
    private val preferences: TtsPreferences,
    private val customModels: com.skald.data.models.CustomModelStore
) {

    /** The model the user picked, used to resolve paths and download targets. */
    @Volatile
    var selectedModel: DeepScanModel = restoreSelection()
        private set

    /** Where the selected deep-scan model lives once downloaded. */
    val modelFile: File
        get() = File(File(application.filesDir, "models"), selectedLlmModel.fileName)

    val heuristic: CharacterAnalyzer = HeuristicCharacterAnalyzer()

    fun isDeepScanModelInstalled(): Boolean = modelFile.exists()

    fun isInstalled(model: DeepScanModel): Boolean =
        File(File(application.filesDir, "models"), model.fileName).exists()

    fun modelFileFor(model: DeepScanModel): File =
        File(File(application.filesDir, "models"), model.fileName)

    fun modelFileFor(model: com.skald.data.models.LlmModel): File =
        File(File(application.filesDir, "models"), model.fileName)

    fun isInstalled(model: com.skald.data.models.LlmModel): Boolean =
        modelFileFor(model).exists()

    /**
     * Every model the picker can offer: the two that ship with the app, plus
     * whatever the user added from the Hub.
     */
    fun availableModels(): List<com.skald.data.models.LlmModel> =
        DeepScanModel.entries.map { it.toLlmModel() } + cachedCustomModels

    /** The selected model in uniform form, whether built-in or user-added. */
    val selectedLlmModel: com.skald.data.models.LlmModel
        get() = availableModels().firstOrNull { it.id == selectedModelId }
            ?: DeepScanModel.DEFAULT.toLlmModel()

    fun selectModel(model: com.skald.data.models.LlmModel) {
        if (model.id == selectedModelId) return
        selectedModelId = model.id
        DeepScanModel.entries.firstOrNull { it.id == model.id }?.let { selectedModel = it }
        runBlocking { preferences.setDeepScanModelId(model.id) }
        logD(TAG, "deep scan model: ${model.id}")
    }

    fun removeCustomModel(model: com.skald.data.models.LlmModel) {
        modelFileFor(model).delete()
        runBlocking { customModels.remove(model.id) }
        refreshCustomModels()
        if (selectedModelId == model.id) selectModel(DeepScanModel.DEFAULT.toLlmModel())
    }

    /**
     * Snapshot of the user's added models.
     *
     * Cached rather than read per call because [modelFile] is on the path of
     * every install check the settings screen makes while recomposing, and a
     * DataStore read there would be I/O in a hot loop.
     */
    @Volatile
    private var cachedCustomModels: List<com.skald.data.models.LlmModel> =
        runBlocking { runCatching { customModels.models.first() }.getOrDefault(emptyList()) }

    fun refreshCustomModels() {
        cachedCustomModels =
            runBlocking { runCatching { customModels.models.first() }.getOrDefault(emptyList()) }
    }

    @Volatile
    private var selectedModelId: String = selectedModel.id

    fun selectModel(model: DeepScanModel) {
        if (model == selectedModel) return
        selectedModel = model
        // Persist synchronously: the write is a single small preference and the
        // caller is the settings screen, where a few milliseconds is invisible.
        selectedModelId = model.id
        runBlocking { preferences.setDeepScanModelId(model.id) }
        logD(TAG, "deep scan model: ${model.id}")
    }

    /**
     * The model-backed analyzer, or null if its model is not installed or this
     * device cannot run the native library. The caller falls back to [heuristic]
     * in that case.
     */
    fun deepScanAnalyzer(): CharacterAnalyzer? {
        val llmOk = LlamaJni.available
        val installed = isDeepScanModelInstalled()
        logD(TAG, "deepScanAnalyzer: llmOk=$llmOk installed=$installed model=${modelFile.absolutePath}")
        return if (llmOk && installed) LlamaCharacterAnalyzer(application, modelFile) else null
    }

    private fun restoreSelection(): DeepScanModel {
        val id = runBlocking { preferences.deepScanModelId.first() }
        val model = DeepScanModel.fromId(id)
        if (model.id != id) {
            // Persisted value pointed at a model we no longer ship; write the
            // default back so the setting and the catalog agree again.
            runBlocking { preferences.setDeepScanModelId(model.id) }
        }
        return model
    }

    private companion object {
        const val TAG = "CharacterAnalyzerProvider"
    }
}
