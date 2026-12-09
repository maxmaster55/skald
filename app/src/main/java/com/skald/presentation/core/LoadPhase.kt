/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.core

/**
 * Where a screen's one list load is: the explicit replacement for the
 * `isLoading` flag Browse and History used to carry. Empty is not a phase —
 * it is [Ready] with nothing in it, decided where the list is known.
 */
sealed interface LoadPhase {
    /** First load, or a retry: the skeleton shows, never a spinner. */
    data object Loading : LoadPhase

    /** The list on screen is the answer to the last load. */
    data object Ready : LoadPhase

    /** The load threw; [detail] is the exception text behind Details. */
    data class Failed(val detail: String) : LoadPhase
}

sealed interface LoadEvent {
    /**
     * A load began. [showSkeleton] is false for pull-to-refresh and other
     * background reloads, which keep the current list on screen.
     */
    data class Started(val showSkeleton: Boolean) : LoadEvent
    data object Succeeded : LoadEvent
    data class Failed(val detail: String) : LoadEvent
}

object LoadMachine {
    fun reduce(phase: LoadPhase, event: LoadEvent): Transition<LoadPhase, Nothing> = when (event) {
        is LoadEvent.Started -> when {
            event.showSkeleton -> Transition(LoadPhase.Loading)
            // A failure screen has no list to keep; a silent reload from it
            // still has to show that something is happening.
            phase is LoadPhase.Failed -> Transition(LoadPhase.Loading)
            else -> phase.stay()
        }
        LoadEvent.Succeeded -> Transition(LoadPhase.Ready)
        is LoadEvent.Failed -> Transition(LoadPhase.Failed(event.detail))
    }
}
