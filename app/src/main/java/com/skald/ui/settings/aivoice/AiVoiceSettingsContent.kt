/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.aivoice

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.skald.data.tts.TtsInstallState
import com.skald.data.tts.service.ModelDownloadService
import com.skald.presentation.model_browser.ModelBrowserScreen
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.navigator.LocalNavigator
import com.skald.ui.navigator.NavigatorBackIconButton
import com.skald.ui.settings.ai.AdvancedSettingsLayout
import com.skald.ui.settings.ai.AiJob
import com.skald.ui.settings.ai.AiModelPickerSheet
import com.skald.ui.settings.ai.AiSettingsLayout
import com.skald.ui.settings.ai.AiSettingsModel
import com.skald.ui.settings.voice.VoicePickerSheet
import com.skald.ui.settings.voice.VoiceSettingsLayout
import com.skald.ui.settings.voice.VoiceSettingsModel

private const val TAB_AI = 0
private const val TAB_VOICE = 1
private const val TAB_ADVANCED = 2

/**
 * AI and Voice used to be separate top-level settings destinations. Users kept
 * looking for narration controls under AI and model controls under Voice, so
 * this hosts both under one destination with a tab per subsection. Each tab
 * still runs its own existing ViewModel, Layout and picker sheet unchanged —
 * only the surrounding chrome (top bar + destination) is merged.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiVoiceSettingsContent(
    navigateBack: () -> Unit
) {
    var tab by remember { mutableIntStateOf(TAB_AI) }

    // Hoisted here rather than inside each tab: the narration model list moved
    // to the AI tab (picking which engine reads a book aloud is the same kind
    // of decision as the other AI jobs), while voice/speed/pitch stayed on the
    // Voice tab, so both tabs now need this one view model's state. The
    // Advanced tab needs both — it's the compute/technical settings pulled off
    // each of the other two.
    val voiceModel: VoiceSettingsModel = hiltViewModel()
    val aiModel: AiSettingsModel = hiltViewModel()

    Scaffold(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.navigationBars),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            AiVoiceSettingsTopBar(
                selectedTab = tab,
                onTabSelected = { tab = it },
                navigateBack = navigateBack
            )
        }
    ) { paddingValues ->
        when (tab) {
            TAB_AI -> AiSettingsTab(paddingValues = paddingValues, voiceModel = voiceModel, model = aiModel)
            TAB_VOICE -> VoiceSettingsTab(paddingValues = paddingValues, voiceModel = voiceModel, model = aiModel)
            else -> AdvancedSettingsTab(paddingValues = paddingValues, voiceModel = voiceModel, model = aiModel)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiVoiceSettingsTopBar(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    navigateBack: () -> Unit
) {
    Column {
        TopAppBar(
            title = { StyledText(stringResource(id = R.string.ai_voice_settings)) },
            navigationIcon = { NavigatorBackIconButton(navigateBack = navigateBack) },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        )
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Tab(
                selected = selectedTab == TAB_AI,
                onClick = { onTabSelected(TAB_AI) },
                text = { StyledText(stringResource(id = R.string.ai_settings)) }
            )
            Tab(
                selected = selectedTab == TAB_VOICE,
                onClick = { onTabSelected(TAB_VOICE) },
                text = { StyledText(stringResource(id = R.string.tts_settings)) }
            )
            Tab(
                selected = selectedTab == TAB_ADVANCED,
                onClick = { onTabSelected(TAB_ADVANCED) },
                text = { StyledText(stringResource(id = R.string.settings_advanced)) }
            )
        }
    }
}

@Composable
private fun AiSettingsTab(
    paddingValues: PaddingValues,
    voiceModel: VoiceSettingsModel,
    model: AiSettingsModel
) {
    val listState = rememberLazyListState()
    val navigator = LocalNavigator.current
    val state by model.state.collectAsStateWithLifecycle()
    val characterModelDownload by model.characterModelDownload.collectAsStateWithLifecycle()
    val qaModelDownload by model.qaModelDownload.collectAsStateWithLifecycle()
    val decisionModelDownload by model.decisionModelDownload.collectAsStateWithLifecycle()
    val searchModelDownload by model.searchModelDownload.collectAsStateWithLifecycle()
    val narrationState by voiceModel.state.collectAsStateWithLifecycle()
    val narrationDownload by voiceModel.download.collectAsStateWithLifecycle()
    val conversionServer by model.conversionServerState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var picker by remember { mutableStateOf<AiJob?>(null) }

    LaunchedEffect(characterModelDownload, decisionModelDownload, searchModelDownload) {
        if (characterModelDownload is TtsInstallState.Installed ||
            decisionModelDownload is TtsInstallState.Installed ||
            searchModelDownload is TtsInstallState.Installed
        ) {
            model.refreshModels()
        }
    }

    LaunchedEffect(narrationDownload?.install) {
        if (narrationDownload?.install is TtsInstallState.Installed) voiceModel.onInstallFinished()
    }

    AiSettingsLayout(
        listState = listState,
        paddingValues = paddingValues,
        state = state,
        characterModelDownload = characterModelDownload,
        qaModelDownload = qaModelDownload,
        decisionModelDownload = decisionModelDownload,
        searchModelDownload = searchModelDownload,
        onOpenPicker = { picker = it },
        onDownloadCharacterModel = {
            state.characterModel?.model?.let { ModelDownloadService.downloadModel(context, it) }
        },
        onDownloadDecisionModel = {
            state.decisionModel?.model?.let { ModelDownloadService.downloadModel(context, it) }
        },
        onDownloadQaModel = {
            state.qaModel?.model?.let { ModelDownloadService.downloadModel(context, it) }
        },
        computeReports = state.computeReports,
        onDownloadSearchModel = { ModelDownloadService.downloadSearchModel(context) },
        onDeepScanChange = model::setDeepScan,
        onOnlineMetadataChange = model::setOnlineMetadata,
        onOfferRecapChange = model::setOfferRecap,
        onFastDecisionsChange = model::setFastDecisions,
        onWifiOnlyDownloadsChange = model::setWifiOnlyDownloads,
        onBrowseModels = { navigator.push(ModelBrowserScreen) },
        narrationModels = narrationState.models,
        narrationDownload = narrationDownload,
        onSelectNarrationEngine = voiceModel::selectEngine,
        onDownloadNarrationModel = { ModelDownloadService.start(context, it) },
        onCancelNarrationDownload = { ModelDownloadService.cancel(context) },
        onDeleteNarrationModel = voiceModel::deleteModel,
        serverModeEnabled = conversionServer.enabled
    )

    picker?.let { job ->
        AiModelPickerSheet(
            job = job,
            state = state,
            onSelectLlm = { model.selectModel(job, it) },
            onSelectEmbedding = model::selectEmbeddingModel,
            onDeleteLlm = model::deleteModel,
            onDeleteEmbedding = model::deleteEmbeddingModel,
            onResetDecisionModel = model::resetDecisionModel,
            onDismiss = { picker = null },
            narrationModels = narrationState.models,
            narrationDownload = narrationDownload,
            computeReports = state.computeReports,
            onSelectNarrationEngine = voiceModel::selectEngine,
            onDownloadNarrationModel = { ModelDownloadService.start(context, it) },
            onCancelNarrationDownload = { ModelDownloadService.cancel(context) },
            onDeleteNarrationModel = voiceModel::deleteModel
        )
    }
}

@Composable
private fun VoiceSettingsTab(paddingValues: PaddingValues, voiceModel: VoiceSettingsModel, model: AiSettingsModel) {
    val listState = rememberLazyListState()
    val state by voiceModel.state.collectAsStateWithLifecycle()
    val download by voiceModel.download.collectAsStateWithLifecycle()
    val previewingVoiceId by voiceModel.previewingVoiceId.collectAsStateWithLifecycle()
    val conversionServer by model.conversionServerState.collectAsStateWithLifecycle()

    var showVoicePicker by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val importVoice = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        voiceModel.importPocketVoice(context.contentResolver, uri, uri.lastPathSegment)
    }

    val selected = state.models.firstOrNull { it.selected }

    LaunchedEffect(selected?.model?.engineId, selected?.installed) {
        val row = selected ?: return@LaunchedEffect
        if (row.installed) voiceModel.loadVoices(row.model.engineId)
    }

    LaunchedEffect(download?.install) {
        if (download?.install is TtsInstallState.Installed) voiceModel.onInstallFinished()
    }

    VoiceSettingsLayout(
        listState = listState,
        paddingValues = paddingValues,
        state = state,
        onSelectVoice = voiceModel::setVoice,
        onOpenVoicePicker = { showVoicePicker = true },
        onSpeedChange = voiceModel::setSpeed,
        onPitchChange = voiceModel::setPitch,
        onSleepTimerChange = voiceModel::setSleepTimer,
        onSkipIntervalChange = voiceModel::setSkipIntervalSeconds,
        onToneBufferChaptersChange = voiceModel::setToneBufferChapters,
        onCharacterVoicesChange = voiceModel::setCharacterVoices,
        onImportPocketVoice = { importVoice.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*")) },
        serverModeEnabled = conversionServer.enabled
    )

    if (showVoicePicker) {
        val sampleText = stringResource(R.string.tts_voice_sample_text)
        VoicePickerSheet(
            voices = state.voices,
            selectedVoiceId = state.selectedVoiceId,
            onSelect = voiceModel::setVoice,
            onDismiss = {
                voiceModel.stopPreview()
                showVoicePicker = false
            },
            previewingVoiceId = previewingVoiceId,
            onPreview = { voiceModel.previewVoice(it, sampleText) },
            onStopPreview = voiceModel::stopPreview
        )
    }
}

/**
 * The compute/technical settings: model backend priority, GPU and NPU
 * switches, and the hardware benchmark. Split out from the AI and Voice tabs
 * so those stay about narration and models, not inference internals.
 */
@Composable
private fun AdvancedSettingsTab(
    paddingValues: PaddingValues,
    voiceModel: VoiceSettingsModel,
    model: AiSettingsModel
) {
    val listState = rememberLazyListState()
    val navigator = LocalNavigator.current
    val state by model.state.collectAsStateWithLifecycle()
    val narrationState by voiceModel.state.collectAsStateWithLifecycle()
    val defaultBufferChapters by model.defaultBufferChapters.collectAsStateWithLifecycle()
    val conversionServer by model.conversionServerState.collectAsStateWithLifecycle()
    val testingServer by model.testingServer.collectAsStateWithLifecycle()
    val serverTestResult by model.serverTestResult.collectAsStateWithLifecycle()
    val lastServerBackend by model.lastServerBackend.collectAsStateWithLifecycle()

    val accelerator = state.accelerator
    val gpuSubtitle = when {
        accelerator != null -> stringResource(
            R.string.model_backend_gpu,
            accelerator.description.ifBlank { accelerator.name }
        )
        // Worth naming rather than reporting a flat "no GPU": the two
        // inference stacks disagree here, and the user is entitled to know
        // the GPU works for search even though it cannot take the
        // generation models.
        state.tfliteGpuAvailable -> stringResource(R.string.model_backend_gpu_search_only)
        !state.runtimeAvailable -> stringResource(R.string.model_backend_unavailable)
        else -> stringResource(R.string.model_backend_none)
    }

    AdvancedSettingsLayout(
        listState = listState,
        paddingValues = paddingValues,
        modelPriority = state.modelPriority,
        onModelPriorityChange = model::setModelPriority,
        gpuEnabled = state.gpuEnabled,
        gpuUsableAnywhere = state.gpuUsableAnywhere,
        gpuSubtitle = gpuSubtitle,
        onGpuChange = model::setGpuAcceleration,
        ttsProvider = narrationState.ttsProvider,
        onTtsProviderChange = voiceModel::setTtsProvider,
        benchmarking = state.benchmarking,
        onRunBenchmark = model::runBenchmark,
        onOpenRanking = { navigator.push(com.skald.presentation.hardware_ranking.HardwareRankingScreen) },
        defaultBufferChapters = defaultBufferChapters,
        onDefaultBufferChaptersChange = model::setDefaultBufferChapters,
        conversionServer = conversionServer,
        onServerEnabledChange = model::setServerEnabled,
        onServerUrlChange = model::setServerUrl,
        onServerApiKeyChange = model::setServerApiKey,
        onServerWholeBookModeChange = model::setServerWholeBookMode,
        testingServer = testingServer,
        serverTestResult = serverTestResult,
        lastServerBackend = lastServerBackend,
        onTestServerConnection = model::testServerConnection
    )
}
