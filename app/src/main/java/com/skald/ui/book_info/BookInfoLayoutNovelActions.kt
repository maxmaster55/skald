/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.book_info

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.presentation.analysis.NovelAnalysisModel
import com.skald.ui.common.components.common.AnalysisProgressCard

/**
 * The state of the background analysis that feeds the Chapters tab and novel
 * search — both entry points now live in [BookInfoActionsGrid], so this is
 * just the progress/retry/resume surface for the pipeline behind them.
 */
@Composable
fun BookInfoLayoutNovelActions(bookId: Int) {
    val analysisModel = hiltViewModel<NovelAnalysisModel>()
    val progress = analysisModel.progress.collectAsStateWithLifecycle()
    val loaded = analysisModel.loaded.collectAsStateWithLifecycle()

    LaunchedEffect(bookId) { analysisModel.init(bookId) }

    if (!loaded.value) return

    AnalysisProgressCard(
        progress = progress.value,
        modifier = Modifier.padding(horizontal = 18.dp),
        onStart = { analysisModel.analyse(force = true) },
        onRetry = { analysisModel.analyse(force = false) },
        onResume = { analysisModel.analyse(force = false) },
        onCancel = { analysisModel.cancel() }
    )
}
