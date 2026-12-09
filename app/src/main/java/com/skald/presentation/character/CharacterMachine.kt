/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.character

import androidx.compose.runtime.Immutable
import com.skald.data.images.ImageCandidate

/** Whether the character page has its row yet. See docs/state-machines.md. */
@Immutable
sealed interface CharacterPhase {
    data object Loading : CharacterPhase
    data object Content : CharacterPhase

    /** The book or the character row is gone (a re-scan can drop a name). */
    data object Missing : CharacterPhase
}

/** The "Replace image" lookup. Not finding a picture is a normal outcome, not an error. */
@Immutable
sealed interface ImageSearch {
    data object Idle : ImageSearch
    data object Searching : ImageSearch
    data class Found(val candidates: List<ImageCandidate>) : ImageSearch
    data object NothingFound : ImageSearch
}

sealed interface ImageSearchEvent {
    data object Start : ImageSearchEvent
    data class Results(val candidates: List<ImageCandidate>) : ImageSearchEvent

    /** A picture was chosen, or the page reloaded: the offer is withdrawn. */
    data object Close : ImageSearchEvent
}

object ImageSearchMachine {
    fun reduce(search: ImageSearch, event: ImageSearchEvent): ImageSearch = when (event) {
        ImageSearchEvent.Start -> ImageSearch.Searching
        is ImageSearchEvent.Results -> when {
            search !is ImageSearch.Searching -> search
            event.candidates.isEmpty() -> ImageSearch.NothingFound
            else -> ImageSearch.Found(event.candidates)
        }
        ImageSearchEvent.Close -> ImageSearch.Idle
    }
}
