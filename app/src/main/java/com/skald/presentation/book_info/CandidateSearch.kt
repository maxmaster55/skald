package com.skald.presentation.book_info

import androidx.compose.runtime.Immutable
import com.skald.data.metadata.BookCandidate

/** An online search for book candidates (covers or metadata) and the pick that applies one. */
@Immutable
sealed interface CandidateSearch {
    data object Idle : CandidateSearch
    data object Searching : CandidateSearch
    data object NoResults : CandidateSearch

    /** The search itself failed (network, server); distinct from [NoResults]. */
    data class SearchFailed(val cause: Throwable) : CandidateSearch
    data class Results(override val candidates: List<BookCandidate>) : WithCandidates
    data class Applying(override val candidates: List<BookCandidate>, val picked: BookCandidate) : WithCandidates
    data class ApplyFailed(override val candidates: List<BookCandidate>) : WithCandidates

    sealed interface WithCandidates : CandidateSearch {
        val candidates: List<BookCandidate>
    }

    sealed interface Event {
        data object Start : Event
        data class Found(val candidates: List<BookCandidate>) : Event
        data class Failed(val cause: Throwable) : Event
        data class Pick(val candidate: BookCandidate) : Event
        data object PickFailed : Event
        data object Reset : Event
    }

    /** The next state, or null when [event] is not allowed in this one. */
    fun on(event: Event): CandidateSearch? = when (event) {
        Event.Start -> if (this is Searching || this is Applying) null else Searching
        is Event.Found -> when {
            this !is Searching -> null
            event.candidates.isEmpty() -> NoResults
            else -> Results(event.candidates)
        }
        is Event.Failed -> if (this is Searching) SearchFailed(event.cause) else null
        is Event.Pick -> when (this) {
            is Results -> if (event.candidate in candidates) Applying(candidates, event.candidate) else null
            is ApplyFailed -> if (event.candidate in candidates) Applying(candidates, event.candidate) else null
            else -> null
        }
        Event.PickFailed -> if (this is Applying) ApplyFailed(candidates) else null
        Event.Reset -> Idle
    }
}
