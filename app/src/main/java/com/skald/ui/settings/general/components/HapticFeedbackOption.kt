/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.general.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings

@Composable
fun HapticFeedbackOption() {
    val settings = LocalSettings.current

    SwitchWithTitle(
        selected = settings.hapticFeedback.value,
        title = stringResource(id = R.string.haptic_feedback_option),
        description = stringResource(id = R.string.haptic_feedback_option_desc)
    ) {
        settings.hapticFeedback.update(!settings.hapticFeedback.lastValue)
    }
}
