/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.model_browser

import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.data.tts.service.ModelDownloadService
import com.skald.presentation.navigator.Screen
import com.skald.ui.model_browser.ModelBrowserContent
import com.skald.ui.navigator.LocalNavigator
import kotlinx.parcelize.Parcelize

/** Search the Hugging Face Hub for a GGUF model and add it to the picker. */
@Parcelize
data object ModelBrowserScreen : Screen, Parcelable {

    @Composable
    override fun Content() {
        val screenModel = hiltViewModel<ModelBrowserModel>()
        val navigator = LocalNavigator.current
        val context = LocalContext.current
        val state = screenModel.state.collectAsStateWithLifecycle()

        ModelBrowserContent(
            state = state.value,
            onQueryChange = screenModel::onQueryChange,
            onSearch = screenModel::search,
            onToggleTag = screenModel::toggleTag,
            onToggleKind = screenModel::toggleKind,
            onOpenRepo = screenModel::openRepo,
            onCloseRepo = screenModel::closeRepo,
            onAddOrDownload = { file ->
                // Added and downloaded in one gesture: a model in the picker that
                // is not on disk is just a row that fails when selected.
                screenModel.addOrDownload(file) { model ->
                    ModelDownloadService.downloadModel(context, model)
                }
            },
            onCancelDownload = {
                ModelDownloadService.cancel(context)
                screenModel.cancelDownload()
            },
            onBack = { navigator.pop() }
        )
    }
}
