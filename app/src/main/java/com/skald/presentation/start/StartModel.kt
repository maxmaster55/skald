/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.start

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.analysis.EmbeddingChoice
import com.skald.data.analysis.EmbeddingEngineProvider
import com.skald.data.embeddings.EmbeddingModel
import com.skald.data.models.LlmModel
import com.skald.data.tts.CharacterAnalyzerProvider
import com.skald.data.tts.DeepScanModel
import com.skald.data.tts.TtsEngineProvider
import com.skald.data.tts.TtsPreferences
import com.skald.domain.tts.TtsEngineId
import com.skald.presentation.mascot.MascotStatusController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The search-model answer: fetch the embedder, or stay on keyword search. */
enum class SearchChoice { DOWNLOAD, SKIP }

/** How the AI picks speakers and answers: fixed options, or free-written text. */
enum class DecisionChoice { FAST, FULL }

/** The narrator: the phone's own voice, or the recommended neural download. */
enum class VoiceChoice { SYSTEM, NEURAL }

/** One generation model offered on the "Language model" question. */
data class LlmOptionUi(
    val model: LlmModel,
    val recommended: Boolean,
    val installed: Boolean
)

/**
 * Everything the "Set up AI" step renders: the four questions, what each one
 * currently answers (nothing, until the user decides or the model is already
 * on disk) and the facts the option cards show.
 */
data class AiSetupUi(
    val searchBytes: Long,
    val searchInstalled: Boolean,
    /** Null until answered; an already installed embedder answers it. */
    val search: SearchChoice?,
    val llmOptions: List<LlmOptionUi>,
    /** A model id, [StartModel.LLM_NONE], or null while unanswered. */
    val llmChoice: String?,
    val decision: DecisionChoice?,
    val voiceName: String,
    val voiceBytes: Long,
    val voiceInstalled: Boolean,
    /** Null until answered; an already installed voice answers it. */
    val voice: VoiceChoice?
) {
    val selectedLlm: LlmOptionUi? get() = llmOptions.firstOrNull { it.model.id == llmChoice }

    /** Continue unlocks once every required question has an answer. */
    val complete: Boolean
        get() = search != null && llmChoice != null && decision != null && voice != null
}

/**
 * Backs the initial-setup flow: the companion's excited greeting when the user
 * lands on the finish screen, and the "Set up AI" questions that decide which
 * models the app downloads and which AI features it turns on.
 *
 * The recommendations are deliberate rather than computed: the defaults the
 * rest of the app falls back to (see [EmbeddingModel.DEFAULT],
 * [DeepScanModel.DEFAULT] and [RECOMMENDED_VOICE]) are exactly the ones a
 * fresh setup should offer.
 */
@HiltViewModel
class StartModel @Inject constructor(
    private val mascotStatus: MascotStatusController,
    private val embeddings: EmbeddingEngineProvider,
    private val analyzers: CharacterAnalyzerProvider,
    private val preferences: TtsPreferences,
    private val engines: TtsEngineProvider
) : ViewModel() {

    /** Plays the excited Love greeting arc across every live bot. */
    fun greet() = mascotStatus.greet()

    /** Bumped when a download lands, since the filesystem cannot be observed. */
    private val refresh = MutableStateFlow(0)

    fun refreshModels() = refresh.update { it + 1 }

    private val searchChoice = MutableStateFlow<SearchChoice?>(null)
    private val llmChoice = MutableStateFlow<String?>(null)
    private val decisionChoice = MutableStateFlow<DecisionChoice?>(null)
    private val voiceChoice = MutableStateFlow<VoiceChoice?>(null)

    val aiSetup: StateFlow<AiSetupUi?> = combine(
        refresh, searchChoice, llmChoice, decisionChoice, voiceChoice
    ) { _, search, llm, decision, voice -> buildUi(search, llm, decision, voice) }
        // A handful of file stats — but on the same principle as
        // AiSettingsModel, disk access never rides the collector's thread.
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun buildUi(
        search: SearchChoice?,
        llm: String?,
        decision: DecisionChoice?,
        voice: VoiceChoice?
    ): AiSetupUi {
        val embedder: EmbeddingChoice = EmbeddingChoice.of(EmbeddingModel.DEFAULT)
        val searchInstalled = embeddings.isInstalled(embedder)
        val voiceModel = engines.engine(RECOMMENDED_VOICE).model
        val voiceInstalled = engines.isInstalled(RECOMMENDED_VOICE)
        return AiSetupUi(
            searchBytes = embedder.bytes,
            searchInstalled = searchInstalled,
            search = search ?: SearchChoice.DOWNLOAD.takeIf { searchInstalled },
            llmOptions = analyzers.availableModels()
                .filter { !it.userAdded }
                .map {
                    LlmOptionUi(
                        model = it,
                        recommended = it.id == DeepScanModel.DEFAULT.id,
                        installed = analyzers.isInstalled(it)
                    )
                },
            llmChoice = llm,
            decision = decision,
            voiceName = voiceModel.displayName,
            voiceBytes = voiceModel.totalDownloadBytes,
            voiceInstalled = voiceInstalled,
            voice = voice ?: VoiceChoice.NEURAL.takeIf { voiceInstalled }
        )
    }

    fun chooseSearch(choice: SearchChoice) {
        searchChoice.value = choice
    }

    /** Picks a generation model for Characters and Questions alike. */
    fun chooseLlm(model: LlmModel) {
        llmChoice.value = model.id
        viewModelScope.launch(Dispatchers.IO) {
            analyzers.selectModel(model)
            // Null makes Questions follow the model chosen here.
            analyzers.selectQaModel(null)
            preferences.setDeepCharacterScan(true)
        }
    }

    /** Declines the language model: the features that need it switch off. */
    fun chooseNoLlm() {
        llmChoice.value = LLM_NONE
        viewModelScope.launch { preferences.setDeepCharacterScan(false) }
    }

    fun chooseDecision(choice: DecisionChoice) {
        decisionChoice.value = choice
        viewModelScope.launch { preferences.setFastDecisions(choice == DecisionChoice.FAST) }
    }

    fun chooseVoice(choice: VoiceChoice) {
        voiceChoice.value = choice
        viewModelScope.launch {
            preferences.setEngine(
                if (choice == VoiceChoice.NEURAL) RECOMMENDED_VOICE else TtsEngineId.SYSTEM
            )
        }
    }

    /**
     * The shared download slot was cancelled, which also drops anything queued
     * behind it; forgetting the unfinished answers keeps the step from
     * silently restarting what the user just stopped.
     */
    fun downloadsCancelled() {
        val ui = aiSetup.value ?: return
        if (ui.search == SearchChoice.DOWNLOAD && !ui.searchInstalled) searchChoice.value = null
        if (ui.selectedLlm?.installed == false) llmChoice.value = null
        if (ui.voice == VoiceChoice.NEURAL && !ui.voiceInstalled) voiceChoice.value = null
    }

    /** Marks first-run AI setup finished so it is not offered again. */
    fun finishSetup() {
        viewModelScope.launch { preferences.setAiSetupDone(true) }
    }

    companion object {
        /** Sentinel [llmChoice] for "None — turn off AI features that need it". */
        const val LLM_NONE = "none"

        /**
         * The narration voice a fresh setup offers: Matcha, which is also the
         * engine [TtsPreferences] defaults to. At ~77 MB it is a mid-sized
         * neural download yet keeps well ahead of playback (real-time
         * factor 0.14) and sounds close to Kokoro; Piper and Kitten are
         * smaller but plainer, Kokoro is larger and too slow for live play.
         */
        val RECOMMENDED_VOICE = TtsEngineId.MATCHA
    }
}
