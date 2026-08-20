/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.general.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings

@Composable
fun NotificationToggleOption() {
    val settings = LocalSettings.current

    SwitchWithTitle(
        selected = settings.notifyAnalysisComplete.value,
        title = stringResource(id = R.string.notify_analysis_complete_option),
        description = stringResource(id = R.string.notify_analysis_complete_option_desc)
    ) {
        settings.notifyAnalysisComplete.update(!settings.notifyAnalysisComplete.lastValue)
    }
}
