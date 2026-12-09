/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.library

import androidx.compose.runtime.Immutable
import com.skald.domain.network.NetworkStatus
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

/**
 * The library reducer's whole state: the list's load [phase] and the
 * [network] it was loaded under. The two are independent axes; the home
 * screen reads both (cached content + offline notice).
 */
@Immutable
data class LibraryHome(
    val phase: LibraryPhase = LibraryPhase.Loading,
    val network: NetworkStatus = NetworkStatus.Online
)

sealed interface LibraryLoadEvent {
    /** [initial] means "show the loading state", not "re-scan behind the list". */
    data class Refresh(val initial: Boolean) : LibraryLoadEvent
    data class Loaded(val bookCount: Int) : LibraryLoadEvent
    data class Failed(val message: String, val hasBooks: Boolean) : LibraryLoadEvent

    /** The default network changed; fed from the ConnectivityManager callback flow. */
    data class Network(val status: NetworkStatus) : LibraryLoadEvent
}

sealed interface LibraryLoadEffect {
    data object Scan : LibraryLoadEffect
}

val LibraryPhase.isLoading: Boolean get() = this is LibraryPhase.Loading

/** True for the initial load too: the first scan is also a refresh in progress. */
val LibraryPhase.isRefreshing: Boolean
    get() = this is LibraryPhase.Loading || this is LibraryPhase.Refreshing

val LibraryHome.isOffline: Boolean get() = network is NetworkStatus.Offline

/**
 * The designed "Offline" Up Next state: a list is on screen and the phone has
 * no internet, so cached content shows under an offline notice. Loading, empty
 * and error keep their own states; being offline does not change them.
 */
val LibraryHome.showsOfflineHome: Boolean
    get() = isOffline && (phase is LibraryPhase.Content || phase is LibraryPhase.Refreshing)

object LibraryMachine {
    fun reduce(
        home: LibraryHome,
        event: LibraryLoadEvent
    ): Transition<LibraryHome, LibraryLoadEffect> = when (event) {
        is LibraryLoadEvent.Network -> reduceNetwork(home, event.status)
        else -> reduce(home.phase, event).let { Transition(home.copy(phase = it.state), it.effects) }
    }

    /**
     * Going offline never touches the list: saved books stay readable. Coming
     * back online re-scans behind a settled list so covers and new chapters
     * catch up; a scan already running will pick that up on its own.
     */
    private fun reduceNetwork(home: LibraryHome, status: NetworkStatus): Transition<LibraryHome, LibraryLoadEffect> {
        if (status == home.network) return home.stay()
        val next = home.copy(network = status)
        val reconnected = status is NetworkStatus.Online && !home.phase.isRefreshing
        return Transition(next, if (reconnected) listOf(LibraryLoadEffect.Scan) else emptyList())
    }

    fun reduce(
        phase: LibraryPhase,
        event: LibraryLoadEvent
    ): Transition<LibraryPhase, LibraryLoadEffect> = when (event) {
        // Connectivity lives on [LibraryHome]; the phase alone ignores it.
        is LibraryLoadEvent.Network -> phase.stay()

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
