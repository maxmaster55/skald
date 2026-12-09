/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.hardware_ranking

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.presentation.mascot.MascotOperation
import com.skald.presentation.mascot.MascotStatusController
import com.skald.data.analysis.EmbeddingEngineProvider
import com.skald.data.compute.ComputeJob
import com.skald.data.compute.ComputeReport
import com.skald.data.compute.ComputeReports
import com.skald.data.tts.CharacterAnalyzerProvider
import com.skald.data.tts.TtsEngineProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * One downloaded model's place in the ranking: a human label plus what was
 * measured. [ComputeReport.job] on its own would show "CHARACTERS" for a
 * model that also answers questions, since [CharacterAnalyzerProvider]
 * publishes generation reports under one nominal job — [label] is what the
 * screen actually shows instead.
 */
data class RankedResult(val label: String, val report: ComputeReport)

data class HardwareRankingState(
    /** Fastest first within each job — a rank position, not a raw list. */
    val rankedByJob: Map<ComputeJob, List<RankedResult>> = emptyMap(),
    /** Downloaded but never measured — shown separately, never scored. */
    val untested: List<Pair<String, ComputeJob>> = emptyList(),
    val sweep: Sweep = Sweep.Idle
)

/**
 * Backs a dedicated ranking screen: every downloaded model, ordered fastest
 * to slowest within its own job, in one place rather than folded into each
 * model's own settings card.
 *
 * Deliberately reads the same [ComputeReports] the AI settings screen writes
 * to and can trigger the identical sweep — this is a second view over shared
 * state, not a second source of truth.
 */
@HiltViewModel
class HardwareRankingModel @Inject constructor(
    private val computeReports: ComputeReports,
    private val embeddings: EmbeddingEngineProvider,
    private val analyzers: CharacterAnalyzerProvider,
    private val ttsEngines: TtsEngineProvider,
    private val mascotStatus: MascotStatusController
) : ViewModel() {

    private val sweep = MutableStateFlow<Sweep>(Sweep.Idle)

    val state: StateFlow<HardwareRankingState> = combine(
        computeReports.reports,
        sweep
    ) { reports, current ->
        val labelled = reports.values.map { report ->
            RankedResult(labelFor(report), report)
        }

        val untestedEmbeddings = embeddings.choices()
            .filter { embeddings.isInstalled(it) && it.requiresDownload && it.id !in reports }
            .map { it.displayName to ComputeJob.SEARCH }
        val untestedGeneration = analyzers.availableModels()
            .filter { analyzers.isInstalled(it) && it.id !in reports }
            .distinctBy { it.id }
            .map { it.displayName to ComputeJob.CHARACTERS }

        HardwareRankingState(
            rankedByJob = labelled
                .groupBy { it.report.job }
                .mapValues { (_, results) ->
                    results.sortedBy { it.report.winner?.msPerOp ?: Double.MAX_VALUE }
                },
            untested = untestedEmbeddings + untestedGeneration,
            sweep = current
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HardwareRankingState())

    /** Same sweep AiSettingsModel.runBenchmark runs — one shared cache, two views onto it. */
    fun runBenchmark() {
        if (dispatch(SweepEvent.Start).none { it == SweepEffect.Run }) return
        viewModelScope.launch {
            val token = mascotStatus.begin(MascotOperation.HARDWARE_TEST)
            try {
                withContext(Dispatchers.IO) {
                    embeddings.choices()
                        .filter { embeddings.isInstalled(it) && it.requiresDownload }
                        .forEach { model -> runCatching { embeddings.probe(model) } }
                    runCatching { embeddings.engine().embed(PROBE_TEXT) }
                    runCatching { analyzers.probeAllGenerationModels() }
                    runCatching { ttsEngines.probeAllInstalled() }
                }
                mascotStatus.success(token)
                dispatch(SweepEvent.Finished)
            } catch (cancelled: CancellationException) {
                mascotStatus.cancel(token)
                dispatch(SweepEvent.Finished)
                throw cancelled
            } catch (failure: Exception) {
                mascotStatus.error(token)
                dispatch(SweepEvent.Failed(failure.message ?: failure::class.java.name))
            }
        }
    }

    private fun dispatch(event: SweepEvent): List<SweepEffect> {
        var effects = emptyList<SweepEffect>()
        sweep.update { current -> RankingMachine.reduce(current, event).also { effects = it.effects }.state }
        return effects
    }

    /** Whichever human name the settings screen would show for this report. */
    private fun labelFor(report: ComputeReport): String =
        embeddings.choices().firstOrNull { it.id == report.engineId }?.displayName
            ?: analyzers.availableModels().firstOrNull { it.id == report.engineId }?.displayName
            ?: report.engineId

    private companion object {
        const val PROBE_TEXT = "The lamplighter walked the length of the street."
    }
}
