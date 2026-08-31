/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.audiobooks

import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.presentation.book_info.BookInfoScreen
import com.skald.presentation.browse.BrowseScreen
import com.skald.presentation.library.LibraryScreen
import com.skald.presentation.navigator.Screen
import com.skald.presentation.settings.SettingsScreen
import com.skald.ui.audiobooks.AudiobooksContent
import com.skald.ui.navigator.LocalNavigator
import kotlinx.parcelize.Parcelize

@Parcelize
data object AudiobooksScreen : Screen, Parcelable {
    @Composable
    override fun Content() {
        val model = hiltViewModel<AudiobooksModel>()
        val state = model.state.collectAsStateWithLifecycle().value
        val navigator = LocalNavigator.current

        AudiobooksContent(
            state = state,
            onOpenBook = { navigator.push(BookInfoScreen(it)) },
            onOpenLibrary = { navigator.push(LibraryScreen, saveInBackStack = false) },
            onBrowse = { navigator.push(BrowseScreen, saveInBackStack = false) },
            onOpenSettings = { navigator.push(SettingsScreen) },
            onPlayOrToggle = model::playOrToggle,
            onResumeGeneration = model::resumeGeneration,
            onPreviousChapter = model::previousChapter,
            onNextChapter = model::nextChapter
        )
    }
}
