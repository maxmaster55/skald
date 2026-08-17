/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.credits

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
fun CreditsTopBar(
    scrollBehavior: TopAppBarScrollBehavior,
    navigateBack: (AboutEvent.OnNavigateBack) -> Unit
) {
    LargeTopAppBar(
        title = {
            StyledText(stringResource(id = R.string.credits_option))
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