/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.voice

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceSettingsContent(
    listState: LazyListState,
    scrollBehavior: TopAppBarScrollBehavior,
    navigateBack: () -> Unit
) {
    val model: VoiceSettingsModel = hiltViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val download by model.download.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var showVoicePicker by remember { mutableStateOf(false) }

    val selected = state.models.firstOrNull { it.selected }

    // Voices come from the model files, so the list can only be built once the
    // selected engine is installed and loaded.
    LaunchedEffect(selected?.model?.engineId, selected?.installed) {
        val row = selected ?: return@LaunchedEffect
        if (row.installed) model.loadVoices(row.model.engineId)
    }

    // A finished download changes what is on disk, which nothing observes.
    LaunchedEffect(download?.install) {
        if (download?.install is TtsInstallState.Installed) model.onInstallFinished()
    }

    Scaffold(
        Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .windowInsetsPadding(WindowInsets.navigationBars),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            VoiceSettingsTopBar(
                scrollBehavior = scrollBehavior,
                navigateBack = navigateBack
            )
        }
    ) { paddingValues ->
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
    }

    if (showVoicePicker) {
        VoicePickerSheet(
            voices = state.voices,
            selectedVoiceId = state.selectedVoiceId,
            onSelect = model::setVoice,
            onDismiss = { showVoicePicker = false }
        )
    }
}
