/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.library

import androidx.compose.runtime.Immutable
import com.skald.presentation.core.Transition
import com.skald.presentation.core.stay

/** Where the library's book list is in its load lifecycle. See docs/state-machines.md. */
@Immutable
sealed interface LibraryPhase {
    /** First scan: nothing to show yet. */
    data object Loading : LibraryPhase

    /** A re-scan is running over a list that is already on screen. */
    data object Refreshing : LibraryPhase

    data object Content : LibraryPhase

    /** The scan finished and found no books (for the current query). */
    data object Empty : LibraryPhase

    /** The scan failed and there is no earlier list to fall back on. */
    data class Error(val message: String) : LibraryPhase
}

sealed interface LibraryLoadEvent {
    /** [initial] means "show the loading state", not "re-scan behind the list". */
    data class Refresh(val initial: Boolean) : LibraryLoadEvent
    data class Loaded(val bookCount: Int) : LibraryLoadEvent
    data class Failed(val message: String, val hasBooks: Boolean) : LibraryLoadEvent
}

sealed interface LibraryLoadEffect {
    data object Scan : LibraryLoadEffect
}

val LibraryPhase.isLoading: Boolean get() = this is LibraryPhase.Loading

/** True for the initial load too: the first scan is also a refresh in progress. */
val LibraryPhase.isRefreshing: Boolean
    get() = this is LibraryPhase.Loading || this is LibraryPhase.Refreshing

object LibraryMachine {
    fun reduce(
        phase: LibraryPhase,
        event: LibraryLoadEvent
    ): Transition<LibraryPhase, LibraryLoadEffect> = when (event) {
        is LibraryLoadEvent.Refresh -> Transition(
            state = if (event.initial || phase is LibraryPhase.Loading) {
                LibraryPhase.Loading
            } else {
                LibraryPhase.Refreshing
            },
            effects = listOf(LibraryLoadEffect.Scan)
        )

        // A result only lands while a scan is running; anything else is stale.
        is LibraryLoadEvent.Loaded -> if (phase.isRefreshing) {
            Transition(if (event.bookCount == 0) LibraryPhase.Empty else LibraryPhase.Content)
        } else {
            phase.stay()
        }

        // Keep the last good list on a transient failure; only an empty
        // library surfaces the error.
        is LibraryLoadEvent.Failed -> if (phase.isRefreshing) {
            Transition(
                if (event.hasBooks) LibraryPhase.Content else LibraryPhase.Error(event.message)
            )
        } else {
            phase.stay()
        }
    }
}
