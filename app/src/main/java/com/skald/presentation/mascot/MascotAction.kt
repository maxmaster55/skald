/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.mascot

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/**
 * What tapping the companion does on the screen you are looking at.
 *
 * The bot floats over every tab, so it is the one control always within
 * reach — but it used to be decoration you could only poke. A screen
 * publishes the single most useful thing it can offer, and the pill becomes a
 * real button for it.
 *
 * @param label describes the action and doubles as the bot's accessibility
 *              label, so screen readers announce a verb rather than "mascot".
 */
data class MascotAction(
    @StringRes val label: Int,
    val onClick: () -> Unit
)

/**
 * Where screens publish their action and the floating pill reads it.
 *
 * This is a shared holder rather than a plain composition local because the
 * pill is a *sibling* of the screen content, not an ancestor — locals only
 * flow downward, so a screen providing one could never reach it. Null means
 * no host is listening, and [SetMascotAction] simply does nothing.
 */
val LocalMascotActionSink = compositionLocalOf<MutableState<MascotAction?>?> { null }

/**
 * Gives the companion a job for as long as this screen is composed, and takes
 * it away again on the way out — so leaving a screen can never strand its
 * action on the bot.
 */
@Composable
fun SetMascotAction(@StringRes label: Int, onClick: () -> Unit) {
    val sink = LocalMascotActionSink.current ?: return
    // The lambda is captured fresh every recomposition, so the action always
    // runs against current state rather than whatever was current when the
    // screen first appeared.
    val latest by rememberUpdatedState(onClick)
    DisposableEffect(sink, label) {
        sink.value = MascotAction(label) { latest() }
        onDispose { sink.value = null }
    }
}
