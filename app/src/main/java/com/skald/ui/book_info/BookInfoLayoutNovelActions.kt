/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.book_info

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.skald.presentation.analysis.NovelAnalysisModel
import com.skald.presentation.chapters.ChaptersScreen
import com.skald.presentation.novel_search.NovelSearchScreen
import com.skald.ui.audiobook.AudiobookCard
import com.skald.ui.common.components.common.AnalysisProgressCard
import com.skald.ui.navigator.LocalNavigator

/**
 * The novel-analysis entry points on the book info screen: the Chapters tab, the
 * search screen, and the state of the background analysis that feeds both.
 */
@Composable
fun BookInfoLayoutNovelActions(bookId: Int) {
    val navigator = LocalNavigator.current
    val analysisModel = hiltViewModel<NovelAnalysisModel>()
    val progress = analysisModel.progress.collectAsStateWithLifecycle()
    val loaded = analysisModel.loaded.collectAsStateWithLifecycle()

    LaunchedEffect(bookId) { analysisModel.init(bookId) }

    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .clip(MaterialTheme.shapes.large),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            BookInfoLayoutActionsItem(
                modifier = Modifier.weight(1f),
                alignmentStart = true,
                title = stringResource(id = R.string.chapters),
                icon = Icons.AutoMirrored.Filled.MenuBook,
                onClick = { navigator.push(ChaptersScreen(bookId = bookId)) }
            )

            BookInfoLayoutActionsItem(
                modifier = Modifier.weight(1f),
                alignmentStart = false,
                title = stringResource(id = R.string.novel_search),
                icon = Icons.Default.Search,
                onClick = { navigator.push(NovelSearchScreen(bookId = bookId)) }
            )
        }

        if (loaded.value) {
            Spacer(Modifier.height(12.dp))
            androidx.compose.material3.TextButton(
                onClick = { analysisModel.fetchDetails() },
                modifier = Modifier.padding(start = 10.dp)
            ) {
                com.skald.ui.common.components.common.StyledText(
                    text = stringResource(id = R.string.book_fetch_details)
                )
            }

            AnalysisProgressCard(
                progress = progress.value,
                modifier = Modifier.padding(horizontal = 18.dp),
                onStart = { analysisModel.analyse(force = true) },
                onRetry = { analysisModel.analyse(force = false) },
                onResume = { analysisModel.analyse(force = false) },
                onCancel = { analysisModel.cancel() }
            )
        }

        Spacer(Modifier.height(12.dp))
        AudiobookCard(bookId = bookId, modifier = Modifier.padding(horizontal = 18.dp))
    }
}
