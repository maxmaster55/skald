/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.settings

import android.os.Parcelable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import kotlinx.parcelize.Parcelize
import com.skald.presentation.navigator.Screen
import com.skald.ui.common.components.top_bar.collapsibleTopAppBarScrollBehavior
import com.skald.ui.navigator.LocalNavigator
import com.skald.ui.settings.voice.VoiceSettingsContent

@Parcelize
object VoiceSettingsScreen : Screen, Parcelable {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.current
        val (scrollBehavior, listState) = TopAppBarDefaults.collapsibleTopAppBarScrollBehavior()

        VoiceSettingsContent(
            listState = listState,
            scrollBehavior = scrollBehavior,
            navigateBack = { navigator.pop() }
        )
    }
}
