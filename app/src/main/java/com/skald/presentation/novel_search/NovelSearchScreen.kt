/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.novel_search

import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.domain.model.analysis.SearchResultType
import com.skald.presentation.character.CharacterScreen
import com.skald.presentation.navigator.Screen
import com.skald.presentation.reader.ReaderScreen
import com.skald.ui.navigator.LocalNavigator
import com.skald.ui.novel_search.NovelSearchContent
import kotlinx.parcelize.Parcelize

/** Semantic + keyword search over one novel, with an optional grounded answer. */
@Parcelize
data class NovelSearchScreen(
    val bookId: Int,
    /** Pre-filled query, used when the reader sends a selected passage here. */
    val initialQuery: String = ""
) : Screen, Parcelable {

    @Composable
    override fun Content() {
        val screenModel = hiltViewModel<NovelSearchModel>()
        val navigator = LocalNavigator.current
        val state = screenModel.state.collectAsStateWithLifecycle()

        LaunchedEffect(bookId) {
            screenModel.init(bookId)
            if (initialQuery.isNotBlank()) {
                screenModel.onEvent(NovelSearchEvent.OnQueryChange(initialQuery))
            }
        }

        NovelSearchContent(
            state = state.value,
            initialQuery = initialQuery,
            onEvent = screenModel::onEvent,
            onOpenCharacter = { character ->
                navigator.push(CharacterScreen(bookId = bookId, entityId = character.id))
            },
            onOpenResult = { result ->
                // A character hit opens their page; only textual hits are a
                // position in the book worth jumping to.
                if (result.type == SearchResultType.CHARACTER && result.entityId >= 0) {
                    navigator.push(CharacterScreen(bookId = bookId, entityId = result.entityId))
                } else if (result.readerIndex >= 0) {
                    navigator.push(
                        ReaderScreen(bookId = bookId, startReaderIndex = result.readerIndex)
                    )
                }
            },
            onBack = { navigator.pop() }
        )
    }
}
