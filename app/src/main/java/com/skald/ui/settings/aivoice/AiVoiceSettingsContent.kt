/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.aivoice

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
import com.skald.data.tts.service.TtsDownloadService
import com.skald.presentation.model_browser.ModelBrowserScreen
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.navigator.LocalNavigator
import com.skald.ui.navigator.NavigatorBackIconButton
import com.skald.ui.settings.ai.AiJob
import com.skald.ui.settings.ai.AiModelPickerSheet
import com.skald.ui.settings.ai.AiSettingsLayout
import com.skald.ui.settings.ai.AiSettingsModel
import com.skald.ui.settings.voice.VoicePickerSheet
import com.skald.ui.settings.voice.VoiceSettingsLayout
import com.skald.ui.settings.voice.VoiceSettingsModel

private const val TAB_AI = 0
private const val TAB_VOICE = 1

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
            TAB_AI -> AiSettingsTab(paddingValues = paddingValues)
            else -> VoiceSettingsTab(paddingValues = paddingValues)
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
        }
    }
}

@Composable
private fun AiSettingsTab(paddingValues: PaddingValues) {
    val listState = rememberLazyListState()
    val navigator = LocalNavigator.current
    val model: AiSettingsModel = hiltViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val characterModelDownload by model.characterModelDownload.collectAsStateWithLifecycle()
    val qaModelDownload by model.qaModelDownload.collectAsStateWithLifecycle()
    val searchModelDownload by model.searchModelDownload.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var picker by remember { mutableStateOf<AiJob?>(null) }

    LaunchedEffect(characterModelDownload, searchModelDownload) {
        if (characterModelDownload is TtsInstallState.Installed ||
            searchModelDownload is TtsInstallState.Installed
        ) {
            model.refreshModels()
        }
    }

    AiSettingsLayout(
        listState = listState,
        paddingValues = paddingValues,
        state = state,
        characterModelDownload = characterModelDownload,
        qaModelDownload = qaModelDownload,
        searchModelDownload = searchModelDownload,
        onOpenPicker = { picker = it },
        onDownloadCharacterModel = {
            state.characterModel?.model?.let { TtsDownloadService.downloadModel(context, it) }
        },
        onDownloadQaModel = {
            state.qaModel?.model?.let { TtsDownloadService.downloadModel(context, it) }
        },
        computeReports = state.computeReports,
        benchmarking = state.benchmarking,
        onRunBenchmark = model::runBenchmark,
        onOpenRanking = { navigator.push(com.skald.presentation.hardware_ranking.HardwareRankingScreen) },
        onDownloadSearchModel = { TtsDownloadService.downloadSearchModel(context) },
        onDeepScanChange = model::setDeepScan,
        onOnlineMetadataChange = model::setOnlineMetadata,
        onGpuChange = model::setGpuAcceleration,
        onModelPriorityChange = model::setModelPriority,
        onTtsProviderAutoChange = model::setTtsProviderAuto,
        onBrowseModels = { navigator.push(ModelBrowserScreen) }
    )

    picker?.let { job ->
        AiModelPickerSheet(
            job = job,
            state = state,
            onSelectLlm = { model.selectModel(job, it) },
            onSelectEmbedding = model::selectEmbeddingModel,
            onDeleteLlm = model::deleteModel,
            onDeleteEmbedding = model::deleteEmbeddingModel,
            onDismiss = { picker = null }
        )
    }
}

@Composable
private fun VoiceSettingsTab(paddingValues: PaddingValues) {
    val listState = rememberLazyListState()
    val model: VoiceSettingsModel = hiltViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val download by model.download.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showVoicePicker by remember { mutableStateOf(false) }

    val selected = state.models.firstOrNull { it.selected }

    LaunchedEffect(selected?.model?.engineId, selected?.installed) {
        val row = selected ?: return@LaunchedEffect
        if (row.installed) model.loadVoices(row.model.engineId)
    }

    LaunchedEffect(download?.install) {
        if (download?.install is TtsInstallState.Installed) model.onInstallFinished()
    }

    VoiceSettingsLayout(
        listState = listState,
        paddingValues = paddingValues,
        state = state,
        download = download,
        onSelectEngine = model::selectEngine,
        onDownload = { TtsDownloadService.start(context, it) },
        onCancelDownload = { TtsDownloadService.cancel(context) },
        onDeleteModel = model::deleteModel,
        onSelectVoice = model::setVoice,
        onOpenVoicePicker = { showVoicePicker = true },
        onSpeedChange = model::setSpeed,
        onSleepTimerChange = model::setSleepTimer,
        onCharacterVoicesChange = model::setCharacterVoices,
        onProviderChange = model::setTtsProvider
    )

    if (showVoicePicker) {
        VoicePickerSheet(
            voices = state.voices,
            selectedVoiceId = state.selectedVoiceId,
            onSelect = model::setVoice,
            onDismiss = { showVoicePicker = false }
        )
    }
}
