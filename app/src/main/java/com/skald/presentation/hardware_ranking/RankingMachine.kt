/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.hardware_ranking

import androidx.compose.runtime.Immutable
import com.skald.presentation.core.Transition
import com.skald.presentation.core.stay

/** The hardware sweep. See docs/state-machines.md. */
@Immutable
sealed interface Sweep {
    data object Idle : Sweep
    data object Running : Sweep
    data class Failed(val message: String) : Sweep
}

sealed interface SweepEvent {
    data object Start : SweepEvent
    data object Finished : SweepEvent
    data class Failed(val message: String) : SweepEvent
}

sealed interface SweepEffect {
    data object Run : SweepEffect
}

object RankingMachine {
    fun reduce(sweep: Sweep, event: SweepEvent): Transition<Sweep, SweepEffect> = when (event) {
        // A multi-minute sweep is never started twice.
        SweepEvent.Start -> if (sweep is Sweep.Running) sweep.stay() else Transition(Sweep.Running, listOf(SweepEffect.Run))
        SweepEvent.Finished -> if (sweep is Sweep.Running) Transition(Sweep.Idle) else sweep.stay()
        is SweepEvent.Failed -> if (sweep is Sweep.Running) Transition(Sweep.Failed(event.message)) else sweep.stay()
    }
}

/** The designed ranking states, derived for the screen's exhaustive `when`. */
@Immutable
sealed interface RankingScreen {
    data object Testing : RankingScreen
    data object Empty : RankingScreen
    data object Content : RankingScreen
    data class Error(val message: String) : RankingScreen
}

/**
 * A running sweep over rows already measured keeps the rows on screen; the
 * orb only takes the page while there is nothing to show yet.
 */
fun rankingScreen(sweep: Sweep, hasRows: Boolean): RankingScreen = when (sweep) {
    Sweep.Running -> if (hasRows) RankingScreen.Content else RankingScreen.Testing
    is Sweep.Failed -> RankingScreen.Error(sweep.message)
    Sweep.Idle -> if (hasRows) RankingScreen.Content else RankingScreen.Empty
}
