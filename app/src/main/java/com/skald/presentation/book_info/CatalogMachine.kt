/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.book_info

import androidx.compose.runtime.Immutable
import com.skald.core.ui.UIText
import com.skald.presentation.core.Transition
import com.skald.presentation.core.stay

/**
 * The novel page's link to its source: whether the chapter list is fresh,
 * being re-asked, failed, or cannot be asked at all. Saved chapters open in
 * every phase. See docs/state-machines.md.
 */
@Immutable
sealed interface CatalogPhase {
    /** Nothing asked yet, or the last answer arrived. */
    data object Idle : CatalogPhase

    data class Refreshing(val source: String) : CatalogPhase

    /** The source did not answer; [message] is the raw cause for "Details". */
    data class Failed(val source: String, val message: UIText) : CatalogPhase

    /** The source is switched off (it needs an API key). */
    data class SourceDisabled(val source: String) : CatalogPhase
}

sealed interface CatalogEvent {
    /** Refresh asked for; [enabled] is whether the source can be asked at all. */
    data class Refresh(val source: String, val enabled: Boolean) : CatalogEvent

    data object Refreshed : CatalogEvent

    data class RefreshFailed(val message: UIText) : CatalogEvent

    /** "Not now" on a notice. */
    data object Dismiss : CatalogEvent
}

sealed interface CatalogEffect {
    data object AskSource : CatalogEffect
}

val CatalogPhase.isRefreshing: Boolean get() = this is CatalogPhase.Refreshing

object CatalogMachine {
    fun reduce(phase: CatalogPhase, event: CatalogEvent): Transition<CatalogPhase, CatalogEffect> =
        when (event) {
            // A second tap while the first request runs does nothing.
            is CatalogEvent.Refresh -> when {
                phase is CatalogPhase.Refreshing -> phase.stay()
                !event.enabled -> Transition(CatalogPhase.SourceDisabled(event.source))
                else -> Transition(CatalogPhase.Refreshing(event.source), listOf(CatalogEffect.AskSource))
            }

            CatalogEvent.Refreshed -> when (phase) {
                is CatalogPhase.Refreshing -> Transition(CatalogPhase.Idle)
                else -> phase.stay()
            }

            is CatalogEvent.RefreshFailed -> when (phase) {
                is CatalogPhase.Refreshing -> Transition(CatalogPhase.Failed(phase.source, event.message))
                else -> phase.stay()
            }

            CatalogEvent.Dismiss -> when (phase) {
                is CatalogPhase.Failed, is CatalogPhase.SourceDisabled -> Transition(CatalogPhase.Idle)
                else -> phase.stay()
            }
        }
}
