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
import com.skald.presentation.model_browser.ModelBrowserScreen
import com.skald.ui.navigator.LocalNavigator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.data.tts.TtsInstallState
import com.skald.data.tts.service.TtsDownloadService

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
    val searchModelDownload by model.searchModelDownload.collectAsStateWithLifecycle()
    val context = LocalContext.current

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
            AiSettingsTopBar(
                scrollBehavior = scrollBehavior,
                navigateBack = navigateBack
            )
        }
    ) { paddingValues ->
        AiSettingsLayout(
            listState = listState,
            paddingValues = paddingValues,
            state = state,
            characterModelDownload = characterModelDownload,
            searchModelDownload = searchModelDownload,
            onDeepScanChange = model::setDeepScan,
            onSelectModel = model::selectModel,
            onDownloadModel = { id ->
                TtsDownloadService.downloadDeepScanModel(context, id)
            },
            onDeleteModel = model::deleteModel,
            onBrowseModels = { navigator.push(ModelBrowserScreen) },
            onCharacterImagesChange = model::setCharacterImages,
            onOnlineMetadataChange = model::setOnlineMetadata,
            onDownloadSearchModel = {
                TtsDownloadService.downloadSearchModel(context)
            },
            onDeleteSearchModel = model::deleteSearchModel
        )
    }
}
