/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.analysis.EmbeddingChoice
import com.skald.data.analysis.EmbeddingEngineProvider
import com.skald.data.llm.ComputeDevice
import com.skald.data.llm.LlamaJni
import com.skald.data.llm.computeDevices
import com.skald.data.llm.workingAccelerators
import com.skald.data.models.LlmModel
import com.skald.presentation.mascot.MascotOperation
import com.skald.presentation.mascot.MascotStatusController
import com.skald.data.audiobook.ConversionServerPreferences
import com.skald.data.tts.CharacterAnalyzerProvider
import com.skald.data.tts.SherpaTtsEngine
import com.skald.data.tts.TtsPreferences
import com.skald.data.tts.remote.RemoteTtsClient
import com.skald.data.tts.remote.ServerBackend
import com.skald.data.tts.service.ModelDownloadService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** The on/off AI preferences, carried together through the state combine. */
private data class AiToggles(
    val onlineMetadata: Boolean,
    val gpu: Boolean,
    val fastDecisions: Boolean,
    val offerRecap: Boolean
)

/** One generation model — built in or added from the Hub. */
data class LlmModelUi(
    val model: LlmModel,
    val installed: Boolean,
    val bytesOnDisk: Long
)

/** One embedder. */
data class EmbeddingModelUi(
    val model: EmbeddingChoice,
    val installed: Boolean,
    val bytesOnDisk: Long
)

/** Local-vs-server audiobook rendering settings, see [ConversionServerPreferences]. */
data class ConversionServerState(
    val enabled: Boolean = false,
    val url: String = "",
    val apiKey: String = "",
    val wholeBookMode: Boolean = false
)

/** Outcome of tapping "Test connection" against the conversion server. */
sealed interface ServerTestResult {
    data object Success : ServerTestResult
    data class Failure(val message: String) : ServerTestResult
}

/**
 * Which job a picker is choosing a model for.
 *
 * The screen is organised by job rather than by model list, because "which
 * model" is never the question a user actually has — "what reads my characters"
 * and "what answers my questions" are, and those happen to be answerable by the
 * same catalogue.
 */
enum class AiJob { CHARACTERS, DECISIONS, QUESTIONS, SEARCH, NARRATION }

data class AiSettingsState(
    val deepScanEnabled: Boolean = false,
    val onlineMetadataEnabled: Boolean = true,
    val gpuEnabled: Boolean = true,
    val fastDecisionsEnabled: Boolean = true,
    val offerRecapEnabled: Boolean = true,
    /** "manual" (default), "speed" or "quality" — see [com.skald.data.tts.TtsPreferences.modelPriority]. */
    val modelPriority: String = com.skald.data.tts.TtsPreferences.PRIORITY_MANUAL,
    /** "cpu", "nnapi", or "auto" — see [com.skald.data.tts.TtsPreferences]. */
    val ttsProvider: String = com.skald.data.tts.TtsPreferences.PROVIDER_AUTO,
    val wifiOnlyDownloads: Boolean = false,

    val llmModels: List<LlmModelUi> = emptyList(),
    val embeddingModels: List<EmbeddingModelUi> = emptyList(),

    val characterModelId: String = "",
    val qaModelId: String = "",
    val searchModelId: String = "",
    /** The model quick decisions actually use, already resolved through "same as Characters". */
    val decisionModelId: String = "",
    /** True while quick decisions simply reuse the Characters model. */
    val decisionFollowsCharacters: Boolean = true,

    /** What each model was actually measured doing, keyed by engine id. Empty means untested. */
    val computeReports: Map<String, com.skald.data.compute.ComputeReport> = emptyMap(),
    val benchmarking: Boolean = false,

    val computeDevices: List<ComputeDevice> = emptyList(),
    val workingAccelerators: List<ComputeDevice> = emptyList(),

    /**
     * Whether TFLite's own GPU delegate runs here — a different question from
     * [workingAccelerators], which only ever describes llama.cpp.
     */
    val tfliteGpuAvailable: Boolean = false
) {
    /**
     * The accelerator that actually works, not merely the one that registered.
     * Reporting registration is how this screen once claimed "Running on GPU"
     * on a device that crashed on its first model load.
     */
    val accelerator: ComputeDevice? get() = workingAccelerators.firstOrNull()
    val runtimeAvailable: Boolean get() = computeDevices.isNotEmpty()

    /**
     * Whether any GPU path exists at all, from either inference stack.
     *
     * The toggle used to be gated on [accelerator] alone, which on a phone whose
     * GPU llama.cpp cannot use left it permanently greyed out — the preference
     * could never be turned on, so it could never be tried. TFLite reaches this
     * GPU even where llama.cpp does not, and that is enough to make the switch
     * worth offering.
     */
    val gpuUsableAnywhere: Boolean get() = accelerator != null || tfliteGpuAvailable

    fun llm(id: String): LlmModelUi? = llmModels.firstOrNull { it.model.id == id }
    fun embedder(id: String): EmbeddingModelUi? = embeddingModels.firstOrNull { it.model.id == id }

    val characterModel: LlmModelUi? get() = llm(characterModelId)
    val qaModel: LlmModelUi? get() = llm(qaModelId)
    val decisionModel: LlmModelUi? get() = llm(decisionModelId)
    val searchModel: EmbeddingModelUi? get() = embedder(searchModelId)

    /** The deep scan is only usable once the model behind it is on disk. */
    val characterModelInstalled: Boolean get() = characterModel?.installed == true
}

/**
 * Backs the AI screen: the optional on-device models, and the features that need
 * them.
 *
 * The screen groups by job — characters, questions, search — and each job names
 * one model. Two of the three draw from the same catalogue, which is why the
 * model lists live here once and each job simply points at an id.
 */
@HiltViewModel
class AiSettingsModel @Inject constructor(
    private val preferences: TtsPreferences,
    private val analyzers: CharacterAnalyzerProvider,
    private val embeddings: EmbeddingEngineProvider,
    private val analysisRepository: com.skald.domain.repository.AnalysisRepository,
    private val computeReports: com.skald.data.compute.ComputeReports,
    private val ttsEngines: com.skald.data.tts.TtsEngineProvider,
    private val mascotStatus: MascotStatusController,
    private val audiobookRepository: com.skald.domain.audiobook.AudiobookRepository,
    private val conversionServerPreferences: ConversionServerPreferences,
    private val remoteTtsClient: RemoteTtsClient
) : ViewModel() {

    private val benchmarking = MutableStateFlow(false)

    /** The default "chapters ahead" cap offered when starting a new audiobook. */
    val defaultBufferChapters: StateFlow<Int> = audiobookRepository.defaultBufferChapters
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    fun setDefaultBufferChapters(count: Int) = viewModelScope.launch {
        audiobookRepository.setDefaultBufferChapters(count)
    }

    val conversionServerState: StateFlow<ConversionServerState> = combine(
        conversionServerPreferences.serverEnabled,
        conversionServerPreferences.serverUrl,
        conversionServerPreferences.serverApiKey,
        conversionServerPreferences.serverWholeBookMode
    ) { enabled, url, apiKey, wholeBook ->
        ConversionServerState(enabled, url, apiKey, wholeBook)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConversionServerState())

    fun setServerEnabled(enabled: Boolean) = viewModelScope.launch {
        conversionServerPreferences.setServerEnabled(enabled)
    }

    fun setServerUrl(url: String) = viewModelScope.launch {
        conversionServerPreferences.setServerUrl(url)
    }

    fun setServerApiKey(key: String) = viewModelScope.launch {
        conversionServerPreferences.setServerApiKey(key)
    }

    fun setServerWholeBookMode(enabled: Boolean) = viewModelScope.launch {
        conversionServerPreferences.setServerWholeBookMode(enabled)
    }

    /**
     * The backend ([RemoteTtsClient.lastBackend]) a server call most recently
     * observed — from an explicit test here, or from a real audiobook
     * conversion having gone through the server. One surface, reused by both.
     */
    val lastServerBackend: StateFlow<ServerBackend?> = remoteTtsClient.lastBackend

    private val _testingServer = MutableStateFlow(false)
    val testingServer: StateFlow<Boolean> = _testingServer.asStateFlow()

    private val _serverTestResult = MutableStateFlow<ServerTestResult?>(null)
    val serverTestResult: StateFlow<ServerTestResult?> = _serverTestResult.asStateFlow()

    fun testServerConnection() = viewModelScope.launch {
        _testingServer.value = true
        _serverTestResult.value = null
        _serverTestResult.value = remoteTtsClient.health().fold(
            onSuccess = { ServerTestResult.Success },
            onFailure = { ServerTestResult.Failure(it.message ?: "Connection failed") }
        )
        _testingServer.value = false
    }

    /**
     * Measures every installed model across all three jobs, one at a time.
     *
     * Deliberately real loads rather than a synthetic benchmark: the number
     * that matters is how a model performs as the app actually runs it, and a
     * separate harness would be measuring something else.
     *
     * Every installed model gets a turn, not only whichever is currently
     * selected — a test that only measured the incumbent left every other
     * model's card reading "Not tested" no matter how many times it ran, which
     * is indistinguishable from a feature that does not work. It is also what
     * [applyModelPriority]'s "Speed" mode depends on: it can only recommend a
     * model that has actually been measured, so a full sweep is what makes
     * auto-selection able to find something better than what is already
     * chosen. Models that are not downloaded are skipped rather than reported
     * as unsupported — nothing is claimed about a file that is absent.
     */
    fun runBenchmark() = viewModelScope.launch {
        val token = mascotStatus.begin(MascotOperation.HARDWARE_TEST)
        benchmarking.value = true
        try {
            withContext(Dispatchers.IO) {
                embeddings.choices()
                    .filter { embeddings.isInstalled(it) && it.requiresDownload }
                    .forEach { model -> runCatching { embeddings.probe(model) } }
                // The engine in use was released by nothing here, but its own
                // report only exists once it has loaded at least once.
                runCatching { embeddings.engine().embed(PROBE_TEXT) }
                // Every installed generation model, not just the two selected.
                runCatching { analyzers.probeAllGenerationModels() }
                // Speech last: it is the slowest of the lot, because each
                // installed voice needs its own load per execution provider.
                runCatching { ttsEngines.probeAllInstalled() }
            }
            mascotStatus.success(token)
        } catch (cancelled: CancellationException) {
            mascotStatus.cancel(token)
            throw cancelled
        } catch (failure: Throwable) {
            mascotStatus.error(token)
            throw failure
        } finally {
            benchmarking.value = false
        }
        // A fresh set of numbers is exactly the moment auto-selection should
        // reconsider — the model it picked last time may no longer be the
        // fastest one measured.
        applyModelPriority()
    }

    /**
     * Points Search, Characters and Questions at the model auto-selection
     * currently prefers, using whatever has already been measured.
     *
     * Runs on demand — when the priority changes or a benchmark finishes —
     * rather than on every state emission. A model switch re-queues every
     * unindexed chunk in the library, so this should happen because something
     * changed, never as a side effect of the screen recomposing.
     */
    fun applyModelPriority() = viewModelScope.launch {
        val priority = runCatching { preferences.modelPriority.first() }
            .getOrDefault(com.skald.data.tts.TtsPreferences.PRIORITY_MANUAL)
        if (priority == com.skald.data.tts.TtsPreferences.PRIORITY_MANUAL) return@launch

        val reports = computeReports.reports.value

        embeddings.choices()
            .filter { embeddings.isInstalled(it) }
            .bestFor(priority, key = { it.id }, quality = { it.dimension.toLong() }, reports = reports)
            ?.let { selectEmbeddingModel(it) }

        val llms = analyzers.availableModels().filter { analyzers.isInstalled(it) }
        llms.bestFor(priority, key = { it.id }, quality = { modelFileFor(it).length() }, reports = reports)
            ?.let {
                selectModel(AiJob.CHARACTERS, it)
                // Only touch the decision model if the user chose one of their
                // own; otherwise it keeps following Characters.
                if (!analyzers.decisionModelFollowsCharacters) selectModel(AiJob.DECISIONS, it)
            }
        llms.bestFor(priority, key = { it.id }, quality = { modelFileFor(it).length() }, reports = reports)
            ?.let { selectModel(AiJob.QUESTIONS, it) }
    }

    /**
     * Picks the best of [this] by [priority]: fastest measured winner for
     * speed, largest [quality] proxy for quality.
     *
     * Speed only considers models with a report — a model nobody has measured
     * cannot be known to be fast, and guessing would defeat the entire point of
     * this screen. Quality needs no measurement, because size is known the
     * moment a file exists on disk.
     */
    private fun <T> List<T>.bestFor(
        priority: String,
        key: (T) -> String,
        quality: (T) -> Long,
        reports: Map<String, com.skald.data.compute.ComputeReport>
    ): T? = when (priority) {
        com.skald.data.tts.TtsPreferences.PRIORITY_SPEED ->
            mapNotNull { model -> reports[key(model)]?.winner?.msPerOp?.let { model to it } }
                .minByOrNull { it.second }?.first
        com.skald.data.tts.TtsPreferences.PRIORITY_QUALITY -> maxByOrNull(quality)
        else -> null
    }

    private fun modelFileFor(model: com.skald.data.models.LlmModel) = analyzers.modelFileFor(model)

    /** Bumped after an install or delete, since the filesystem cannot be observed. */
    private val refresh = MutableStateFlow(0)

    /**
     * Read outside the state combine() below, which is already at its
     * five-flow ceiling (see the same pattern in VoiceSettingsModel).
     */
    @Volatile
    private var wifiOnlyDownloadsValue: Boolean = false

    init {
        viewModelScope.launch {
            preferences.wifiOnlyDownloads.collect {
                wifiOnlyDownloadsValue = it
                refresh.update { n -> n + 1 }
            }
        }
    }

    val state: StateFlow<AiSettingsState> = combine(
        preferences.deepCharacterScan,
        preferences.deepScanModelId,
        // combine() tops out at five flows, so the toggles ride together.
        combine(
            preferences.onlineMetadata,
            preferences.gpuAcceleration,
            preferences.fastDecisions,
            preferences.offerRecap
        ) { metadata, gpu, fast, recap -> AiToggles(metadata, gpu, fast, recap) },
        combine(
            preferences.qaModelId,
            preferences.modelPriority,
            preferences.ttsProvider,
            // Not read for its value: the resolved model comes from the provider
            // below. It is here so a change re-runs this block.
            preferences.decisionModelId
        ) { qaModelId, priority, ttsProvider, _ -> Triple(qaModelId, priority, ttsProvider) },
        combine(refresh, computeReports.reports, benchmarking) { _, reports, busy -> reports to busy }
    ) { deepScan, characterModelId, toggles, qaJoint, compute ->
        val (onlineMetadata, gpu, fastDecisions, offerRecap) = toggles
        val (qaModelId, priority, ttsProvider) = qaJoint
        val (reports, busy) = compute
        val ttsProviderAuto = ttsProvider == com.skald.data.tts.TtsPreferences.PROVIDER_AUTO

        AiSettingsState(
            deepScanEnabled = deepScan,
            onlineMetadataEnabled = onlineMetadata,
            gpuEnabled = gpu,
            fastDecisionsEnabled = fastDecisions,
            offerRecapEnabled = offerRecap,
            computeReports = reports,
            benchmarking = busy,
            modelPriority = priority,
            ttsProvider = ttsProvider,
            wifiOnlyDownloads = wifiOnlyDownloadsValue,

            llmModels = analyzers.availableModels().map { model ->
                val file = analyzers.modelFileFor(model)
                LlmModelUi(
                    model = model,
                    installed = file.exists(),
                    bytesOnDisk = if (file.exists()) file.length() else 0
                )
            },
            embeddingModels = embeddings.choices().map { model ->
                val file = embeddings.modelFileFor(model)
                EmbeddingModelUi(
                    model = model,
                    installed = embeddings.isInstalled(model),
                    bytesOnDisk = if (file?.exists() == true) file.length() else 0
                )
            },

            characterModelId = characterModelId,
            // Blank means "same as the scan model", which is resolved here so the
            // UI never has to know about that fallback.
            qaModelId = qaModelId.ifBlank { analyzers.qaModel.id },
            searchModelId = embeddings.selectedModel.id,
            decisionModelId = analyzers.decisionModel.id,
            decisionFollowsCharacters = analyzers.decisionModelFollowsCharacters,

            computeDevices = LlamaJni.computeDevices(),
            workingAccelerators = LlamaJni.workingAccelerators(),
            tfliteGpuAvailable = runCatching {
                org.tensorflow.lite.gpu.CompatibilityList().isDelegateSupportedOnThisDevice
            }.getOrDefault(false)
        )
    }
        // The block above stats every model file and calls into llama.cpp. combine
        // does not switch threads, and stateIn collects on viewModelScope, so
        // without this all of that runs on the main thread every time a
        // preference changes.
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiSettingsState())

    /**
     * The two generation jobs can point at different models, but both
     * downloads run through the same service and the same underlying flow —
     * without filtering by id here, downloading either model lit up both
     * cards' progress bars, since they were literally observing the same
     * StateFlow. Each job now only ever sees progress for its own model.
     */
    val characterModelDownload: StateFlow<com.skald.data.tts.TtsInstallState?> = combine(
        state, ModelDownloadService.deepScanState
    ) { s, download -> download?.takeIf { it.first == s.characterModelId }?.second }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val qaModelDownload: StateFlow<com.skald.data.tts.TtsInstallState?> = combine(
        state, ModelDownloadService.deepScanState
    ) { s, download -> download?.takeIf { it.first == s.qaModelId }?.second }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val decisionModelDownload: StateFlow<com.skald.data.tts.TtsInstallState?> = combine(
        state, ModelDownloadService.deepScanState
    ) { s, download -> download?.takeIf { it.first == s.decisionModelId }?.second }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val searchModelDownload = ModelDownloadService.searchModelState

    fun setDeepScan(enabled: Boolean) = viewModelScope.launch {
        preferences.setDeepCharacterScan(enabled)
    }

    fun setOnlineMetadata(enabled: Boolean) = viewModelScope.launch {
        preferences.setOnlineMetadata(enabled)
    }

    fun setOfferRecap(enabled: Boolean) = viewModelScope.launch {
        preferences.setOfferRecap(enabled)
    }

    fun setFastDecisions(enabled: Boolean) = viewModelScope.launch {
        preferences.setFastDecisions(enabled)
    }

    fun setGpuAcceleration(enabled: Boolean) = viewModelScope.launch {
        preferences.setGpuAcceleration(enabled)
        // The loaded contexts were built with the old layer count.
        embeddings.release()
        refreshModels()
    }

    fun selectModel(job: AiJob, model: LlmModel) {
        when (job) {
            AiJob.CHARACTERS -> analyzers.selectModel(model)
            AiJob.QUESTIONS -> analyzers.selectQaModel(model)
            AiJob.DECISIONS -> analyzers.selectDecisionModel(model)
            AiJob.SEARCH, AiJob.NARRATION -> Unit
        }
        refreshModels()
    }

    /** Quick decisions go back to reusing whichever model Characters uses. */
    fun resetDecisionModel() {
        analyzers.selectDecisionModel(null)
        refreshModels()
    }

    fun selectEmbeddingModel(model: EmbeddingChoice) {
        val changed = model.id != embeddings.selectedModel.id
        embeddings.selectModel(model)
        // Stored vectors belong to the previous engine and match nothing under
        // the new one, so every indexed book has to be queued for re-embedding.
        // Without this the switch looks like it did nothing — search simply
        // stops returning semantic hits.
        if (changed) viewModelScope.launch { analysisRepository.invalidateEmbeddings() }
        refreshModels()
    }

    fun deleteModel(model: LlmModel) {
        // A model the user added leaves the picker entirely; a built-in one only
        // loses its file, because it is still on offer.
        if (model.userAdded) {
            analyzers.removeCustomModel(model)
        } else {
            analyzers.modelFileFor(model).delete()
        }
        if (model.id == analyzers.selectedLlmModel.id) {
            viewModelScope.launch { preferences.setDeepCharacterScan(false) }
        }
        refreshModels()
    }

    fun deleteEmbeddingModel(model: EmbeddingChoice) {
        embeddings.modelFileFor(model)?.delete()
        refreshModels()
    }

    fun setModelPriority(priority: String) = viewModelScope.launch {
        preferences.setModelPriority(priority)
        applyModelPriority()
    }

    fun setWifiOnlyDownloads(enabled: Boolean) = viewModelScope.launch {
        preferences.setWifiOnlyDownloads(enabled)
    }

    fun setTtsProvider(provider: String) = viewModelScope.launch {
        preferences.setTtsProvider(provider)
        // Provider choice is fixed into the native ONNX session at load time.
        // Recreate the effective loaded engine (which may be a fallback voice),
        // rather than merely changing a preference that has no effect until the
        // next app/session start.
        ttsEngines.reloadLoaded()
    }

    fun refreshModels() = refresh.update { it + 1 }

    private companion object {
        const val PROBE_TEXT = "The lamplighter walked the length of the street."
    }
}
