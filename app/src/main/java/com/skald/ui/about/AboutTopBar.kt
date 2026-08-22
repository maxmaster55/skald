/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.about

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.presentation.about.AboutEvent
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.navigator.NavigatorBackIconButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutTopBar(
    scrollBehavior: TopAppBarScrollBehavior,
    navigateBack: (AboutEvent.OnNavigateBack) -> Unit
) {
    LargeTopAppBar(
        title = {
            StyledText(stringResource(id = R.string.about_screen))
        },
        navigationIcon = {
            NavigatorBackIconButton(navigateBack = { navigateBack(AboutEvent.OnNavigateBack) })
        },
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    )
}