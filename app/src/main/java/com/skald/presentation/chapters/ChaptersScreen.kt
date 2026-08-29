/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.chapters

import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.presentation.navigator.Screen
import com.skald.presentation.reader.ReaderScreen
import com.skald.ui.chapters.ChaptersContent
import com.skald.ui.navigator.LocalNavigator
import kotlinx.parcelize.Parcelize

/**
 * The Chapters tab of a novel: every chapter with its metadata, searchable, and
 * one tap from the reader.
 */
@Parcelize
data class ChaptersScreen(val bookId: Int) : Screen, Parcelable {

    @Composable
    override fun Content() {
        val screenModel = hiltViewModel<ChaptersModel>()
        val navigator = LocalNavigator.current
        val state = screenModel.state.collectAsStateWithLifecycle()

        LaunchedEffect(bookId) {
            screenModel.init(bookId)
        }

        ChaptersContent(
            bookId = bookId,
            state = state.value,
            onEvent = screenModel::onEvent,
            onOpenChapter = { chapter ->
                // The reader is told where to land rather than being asked to
                // find the chapter again: the reader index was stored at
                // detection time precisely so this jump is free.
                navigator.push(
                    ReaderScreen(bookId = bookId, startReaderIndex = chapter.readerIndex)
                )
            },
            onBack = { navigator.pop() }
        )
    }
}
