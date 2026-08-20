/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.ai

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.data.tts.TtsInstallState
import com.skald.data.tts.service.TtsDownloadService
import com.skald.presentation.model_browser.ModelBrowserScreen
import com.skald.ui.navigator.LocalNavigator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSettingsContent(
    listState: LazyListState,
    scrollBehavior: TopAppBarScrollBehavior,
    navigateBack: () -> Unit
) {
    val navigator = LocalNavigator.current
    val model: AiSettingsModel = hiltViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val characterModelDownload by model.characterModelDownload.collectAsStateWithLifecycle()
    val qaModelDownload by model.qaModelDownload.collectAsStateWithLifecycle()
    val searchModelDownload by model.searchModelDownload.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var picker by remember { mutableStateOf<AiJob?>(null) }

    // A finished download changes what is on disk, which nothing observes.
    LaunchedEffect(characterModelDownload, searchModelDownload) {
        if (characterModelDownload is TtsInstallState.Installed ||
            searchModelDownload is TtsInstallState.Installed
        ) {
            model.refreshModels()
        }
    }

    Scaffold(
        Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .windowInsetsPadding(WindowInsets.navigationBars),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            AiSettingsTopBar(scrollBehavior = scrollBehavior, navigateBack = navigateBack)
        }
    ) { paddingValues ->
        AiSettingsLayout(
            listState = listState,
            paddingValues = paddingValues,
            state = state,
            characterModelDownload = characterModelDownload,
            qaModelDownload = qaModelDownload,
            searchModelDownload = searchModelDownload,
            onOpenPicker = { picker = it },
            onDownloadCharacterModel = {
                // Download whichever model that job currently points at.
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
    }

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
