/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.start

import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.skald.core.language.Language
import com.skald.presentation.navigator.StackEvent
import com.skald.presentation.start.StartModel
import com.skald.presentation.start.StartScreen
import com.skald.ui.common.model.ListItem

@Composable
fun StartContent(
    currentPage: Int,
    stackEvent: StackEvent,
    languages: List<ListItem<Language>>,
    updateLanguage: (Language) -> Unit,
    startModel: StartModel,
    navigateForward: () -> Unit,
    navigateBack: () -> Unit,
    navigateToBrowse: () -> Unit,
) {
    StartContentTransition(
        modifier = Modifier.background(MaterialTheme.colorScheme.surface),
        targetValue = when {
            currentPage in 0..2 -> StartScreen.SETTINGS
            currentPage == 3 -> StartScreen.AI_MODELS
            else -> StartScreen.DONE
        },
        stackEvent = stackEvent
    ) { page ->
        when (page) {
            StartScreen.SETTINGS -> {
                StartSettings(
                    currentPage = currentPage,
                    stackEvent = stackEvent,
                    languages = languages,
                    updateLanguage = updateLanguage,
                    navigateForward = navigateForward
                )
            }

            StartScreen.AI_MODELS -> {
                StartAiModels(
                    model = startModel,
                    navigateForward = navigateForward
                )
            }

            StartScreen.DONE -> {
                StartDone(
                    navigateToBrowse = navigateToBrowse,
                    greet = startModel::greet
                )
            }
        }
    }

    StartBackHandler(
        navigateBack = navigateBack
    )
}