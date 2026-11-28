/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.settings

import android.os.Parcelable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.parcelize.Parcelize
import com.skald.presentation.navigator.Screen
import com.skald.presentation.plugins.PluginsModel
import com.skald.ui.common.components.top_bar.collapsibleTopAppBarScrollBehavior
import com.skald.ui.navigator.LocalNavigator
import com.skald.ui.settings.plugins.PluginManagerContent

@Parcelize
object PluginSettingsScreen : Screen, Parcelable {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.current
        val model: PluginsModel = hiltViewModel()
        val (scrollBehavior, listState) = TopAppBarDefaults.collapsibleTopAppBarScrollBehavior()

        PluginManagerContent(
            model = model,
            listState = listState,
            scrollBehavior = scrollBehavior,
            navigateBack = { navigator.pop() }
        )
    }
}
