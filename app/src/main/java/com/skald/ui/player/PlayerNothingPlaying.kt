/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.placeholder.EmptyPlaceholder

/** The full player with no book loaded: say so instead of showing dead controls. */
@Composable
fun PlayerNothingPlaying(onBack: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        EmptyPlaceholder(
            modifier = Modifier.align(Alignment.Center),
            message = stringResource(R.string.player_nothing_playing),
            actionTitle = stringResource(R.string.player_go_back),
            action = onBack
        )
    }
}
