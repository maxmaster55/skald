/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.settings

import android.os.Parcelable
import androidx.compose.runtime.Composable
import kotlinx.parcelize.Parcelize
import com.skald.presentation.navigator.Screen
import com.skald.ui.navigator.LocalNavigator
import com.skald.ui.settings.aivoice.AiVoiceSettingsContent

/**
 * AI settings and Voice (narration) settings used to be two separate top-level
 * destinations. Users kept looking for narration controls under "AI" and model
 * controls under "Voice" because both screens are really "how the app talks to
 * you" — one config surface split in two for no reason visible from the UI.
 * This merges them into one destination with an AI tab and a Voice tab, each
 * still backed by its own existing ViewModel/Layout/picker sheet — the tab
 * switch owns its own scroll state because the two tabs are unrelated lists,
 * not one continuous one.
 */
@Parcelize
object AiVoiceSettingsScreen : Screen, Parcelable {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.current

        AiVoiceSettingsContent(
            navigateBack = { navigator.pop() }
        )
    }
}
