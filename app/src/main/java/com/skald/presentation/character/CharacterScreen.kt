/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.character

import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.presentation.navigator.Screen
import com.skald.ui.character.CharacterContent
import com.skald.ui.navigator.LocalNavigator
import kotlinx.parcelize.Parcelize

/** One character of one novel. */
@Parcelize
data class CharacterScreen(val bookId: Int, val entityId: Long) : Screen, Parcelable {

    @Composable
    override fun Content() {
        val screenModel = hiltViewModel<CharacterModel>()
        val navigator = LocalNavigator.current
        val state = screenModel.state.collectAsStateWithLifecycle()

        LaunchedEffect(bookId, entityId) {
            screenModel.init(bookId, entityId)
        }

        CharacterContent(
            state = state.value,
            onFindAlternatives = screenModel::findAlternatives,
            onChoose = { screenModel.choose(it) },
            onRemoveImage = screenModel::removeImage,
            onBack = { navigator.pop() }
        )
    }
}
