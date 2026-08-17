/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.SharedFlow
import com.skald.R
import com.skald.core.helpers.toggle
import com.skald.presentation.browse.BrowseEffect
import com.skald.presentation.library.LibraryScreen
import com.skald.presentation.settings.BrowseSettingsScreen
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.common.helpers.showToast
import com.skald.ui.navigator.LocalNavigator

@Composable
fun BrowseEffects(effects: SharedFlow<BrowseEffect>, focusRequester: FocusRequester) {
    val navigator = LocalNavigator.current
    val settings = LocalSettings.current
    val context = LocalContext.current

    LaunchedEffect(effects, focusRequester, context, navigator, settings.browsePinnedPaths.value) {
        effects.collect { effect ->
            when (effect) {
                is BrowseEffect.OnRequestFocus -> {
                    focusRequester.requestFocus()
                }

                is BrowseEffect.OnBooksAdded -> {
                    context.getString(R.string.books_added)
                        .showToast(context = context)
                }

                is BrowseEffect.OnNavigateToLibrary -> {
                    navigator.push(LibraryScreen, saveInBackStack = false)
                }

                is BrowseEffect.OnUpdatePinnedPaths -> {
                    settings.browsePinnedPaths.update(
                        settings.browsePinnedPaths.lastValue.toggle(effect.path)
                    )
                }

                is BrowseEffect.OnNavigateToBrowseSettings -> {
                    navigator.push(BrowseSettingsScreen)
                }
            }
        }
    }
}