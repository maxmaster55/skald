/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.common.IconButton
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.navigator.NavigatorBackIconButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsTopBar(
    scrollBehavior: TopAppBarScrollBehavior,
    navigateToStart: () -> Unit,
    navigateBack: () -> Unit,
    showBack: Boolean = true
) {
    LargeTopAppBar(
        title = {
            StyledText(stringResource(id = R.string.settings_screen))
        },
        navigationIcon = {
            if (showBack) NavigatorBackIconButton(navigateBack = navigateBack)
        },
        actions = {
            IconButton(
                icon = Icons.Outlined.RestartAlt,
                contentDescription = R.string.reset_start_content_desc,
                disableOnClick = false
            ) {
                navigateToStart()
            }
        },
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    )
}
