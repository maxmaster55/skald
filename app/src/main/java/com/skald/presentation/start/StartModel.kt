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
import com.skald.presentation.mascot.MascotStatusController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** One recommended model row on the setup flow's AI step. */
data class RecommendedModelUi(
    val id: String,
    val name: String,
    val description: String,
    val bytes: Long,
    /** Ask & analysis degrades without this one. */
    val required: Boolean,
    val installed: Boolean,
    /**
     * Generation models carry their own catalogue entry to the download
     * service; embeddings ride the fixed semantic-search slot instead.
     */
    val llm: LlmModel? = null
)

/**
 * Backs the initial-setup flow: the companion's excited greeting when the user
 * lands on the finish screen, and the short list of models that make Ask &
 * analysis work out of the box.
 *
 * The recommendations are deliberate rather than computed: the defaults the
 * rest of the app falls back to (see [EmbeddingModel.DEFAULT] and
 * [DeepScanModel.DEFAULT]) are exactly the ones a fresh setup should offer.
 */
@HiltViewModel
class StartModel @Inject constructor(
    private val mascotStatus: MascotStatusController,
    private val embeddings: EmbeddingEngineProvider,
    private val analyzers: CharacterAnalyzerProvider
) : ViewModel() {

    /** Plays the excited Love greeting arc across every live bot. */
    fun greet() = mascotStatus.greet()

    /** Bumped when a download lands, since the filesystem cannot be observed. */
    private val refresh = MutableStateFlow(0)

    fun refreshModels() = refresh.update { it + 1 }

    val recommendedModels: StateFlow<List<RecommendedModelUi>> = refresh.map {
        listOf(recommendedEmbedder(), recommendedGenerator())
    }
        // Two file stats — but on the same principle as AiSettingsModel, disk
        // access never rides the collector's thread.
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The embedder the analysis pipeline uses unless the user changes it. */
    private fun recommendedEmbedder(): RecommendedModelUi {
        val model: EmbeddingChoice = EmbeddingChoice.of(EmbeddingModel.DEFAULT)
        return RecommendedModelUi(
            id = model.id,
            name = model.displayName,
            description = model.description,
            bytes = model.bytes,
            required = true,
            installed = embeddings.isInstalled(model)
        )
    }

    /** The fast generation model behind the deep scan and Questions. */
    private fun recommendedGenerator(): RecommendedModelUi {
        val model = DeepScanModel.DEFAULT.toLlmModel()
        return RecommendedModelUi(
            id = model.id,
            name = model.displayName,
            description = model.description,
            bytes = model.bytes,
            required = false,
            installed = analyzers.modelFileFor(model).exists(),
            llm = model
        )
    }
}
