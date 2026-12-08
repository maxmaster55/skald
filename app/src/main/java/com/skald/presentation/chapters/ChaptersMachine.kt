/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.chapters

import androidx.compose.runtime.Immutable
import com.skald.domain.model.analysis.AnalysisProgress
import com.skald.presentation.core.Transition
import com.skald.presentation.core.stay

/** The chapter list's lifecycle on the novel page. See docs/state-machines.md. */
@Immutable
sealed interface ChaptersPhase {
    /** The stored chapter list has not been read yet. */
    data object Loading : ChaptersPhase

    /** A non-blank query is being matched; the previous list stays visible. */
    data object Searching : ChaptersPhase

    data object Content : ChaptersPhase

    /** No chapters — none stored yet, or none matching the query. */
    data object Empty : ChaptersPhase
}

/** The analysis card's input: unknown until the stored progress has been read once. */
@Immutable
sealed interface AnalysisStatus {
    data object NotLoaded : AnalysisStatus
    data class Loaded(val progress: AnalysisProgress?) : AnalysisStatus
}

sealed interface ChaptersLoadEvent {
    data class ChaptersArrived(val count: Int, val query: String) : ChaptersLoadEvent
    data class QueryChanged(val query: String) : ChaptersLoadEvent
    data class SearchFinished(val count: Int) : ChaptersLoadEvent
}

sealed interface ChaptersLoadEffect {
    /** Re-run the search for [query] against the current chapters. */
    data class RunSearch(val query: String) : ChaptersLoadEffect
}

object ChaptersMachine {
    fun reduce(
        phase: ChaptersPhase,
        event: ChaptersLoadEvent
    ): Transition<ChaptersPhase, ChaptersLoadEffect> = when (event) {
        // The stored list changed under an active query: the query's results
        // are stale, so search again instead of showing the unfiltered list.
        is ChaptersLoadEvent.ChaptersArrived -> if (event.query.isBlank()) {
            Transition(listed(event.count))
        } else {
            Transition(ChaptersPhase.Searching, listOf(ChaptersLoadEffect.RunSearch(event.query)))
        }

        // Search runs debounced, so the effect is issued by the query stream,
        // not here; a cleared query is answered from memory.
        is ChaptersLoadEvent.QueryChanged ->
            if (event.query.isNotBlank()) Transition(ChaptersPhase.Searching) else phase.stay()

        is ChaptersLoadEvent.SearchFinished -> if (phase is ChaptersPhase.Loading) {
            // A blank-query "search" answered before the list arrived must not
            // claim the book has no chapters.
            if (event.count == 0) phase.stay() else Transition(ChaptersPhase.Content)
        } else {
            Transition(listed(event.count))
        }
    }

    private fun listed(count: Int): ChaptersPhase =
        if (count == 0) ChaptersPhase.Empty else ChaptersPhase.Content
}
