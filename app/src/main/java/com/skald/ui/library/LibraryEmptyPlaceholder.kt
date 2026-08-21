/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.materialmascot.MaterialMascot
import com.skald.ui.settings.general.components.currentMascotConfig
import com.skald.R
import com.skald.presentation.library.LibraryEvent
import com.skald.ui.common.components.placeholder.EmptyPlaceholder
import com.skald.ui.theme.Transitions

@Composable
fun BoxScope.LibraryEmptyPlaceholder(
    isLoading: Boolean,
    isRefreshing: Boolean,
    isBooksEmpty: Boolean,
    navigateToBrowse: (LibraryEvent.OnNavigateToBrowse) -> Unit
) {
    AnimatedVisibility(
        visible = !isLoading
                && !isRefreshing
                && isBooksEmpty,
        modifier = Modifier.align(Alignment.Center),
        enter = Transitions.DefaultTransitionIn,
        exit = fadeOut(tween(0))
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MaterialMascot(
                modifier = Modifier.size(76.dp).padding(bottom = 4.dp),
                config = currentMascotConfig(),
                contentDescription = null
            )
            EmptyPlaceholder(
            message = stringResource(id = R.string.library_empty),
            icon = painterResource(id = R.drawable.empty_library),
            actionTitle = stringResource(id = R.string.add_book)
            ) {
                navigateToBrowse(LibraryEvent.OnNavigateToBrowse)
            }
        }
    }
}