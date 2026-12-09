/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.reader

import androidx.compose.runtime.Immutable
import com.skald.R
import com.skald.core.ui.UIText
import com.skald.presentation.core.Transition
import com.skald.presentation.core.stay

/** The reader's text lifecycle. See docs/state-machines.md. */
@Immutable
sealed interface ReaderPhase {
    /** Parsing has not yet produced a positioned first screen of text. */
    data object Loading : ReaderPhase

    /** Text is on screen at the restored or requested position (more may still stream in). */
    data object Reading : ReaderPhase

    /**
     * An online novel scrolled to the end of its last saved chapter. The card at
     * the bottom offers the next chapter, or says the reader is caught up.
     */
    data object EndOfAvailable : ReaderPhase

    /** Asking the source for chapter [position]; the saved text stays on screen. */
    data class FetchingChapter(val position: Int) : ReaderPhase

    /** Chapter [position] did not arrive. The book stays open at the saved place. */
    data class ChapterError(val position: Int, val message: UIText) : ReaderPhase

    /** Parsing finished without producing any text. */
    data object Empty : ReaderPhase

    /** The book itself could not be opened. */
    data class Error(val message: UIText) : ReaderPhase
}

sealed interface ReaderLoadEvent {
    data object Open : ReaderLoadEvent

    /** The first screen of text has been scrolled to its position. */
    data object Positioned : ReaderLoadEvent

    /** Parsing ended; [receivedAny] is false when the book yielded no text. */
    data class Finished(val receivedAny: Boolean) : ReaderLoadEvent

    data class Failed(val message: UIText) : ReaderLoadEvent

    /** The last line of an online novel's saved text is on screen. */
    data object ReachedEnd : ReaderLoadEvent

    /** Scrolled back up from the end. */
    data object LeftEnd : ReaderLoadEvent

    /** Load chapter [position] from the source (first try or Try again). */
    data class FetchChapter(val position: Int) : ReaderLoadEvent

    /** The source sent the chapter and it is saved. */
    data object ChapterFetched : ReaderLoadEvent

    data class ChapterFailed(val position: Int, val message: UIText) : ReaderLoadEvent

    /** "Back to ch. N" on the chapter error: keep reading what is saved. */
    data object BackToSaved : ReaderLoadEvent
}

sealed interface ReaderLoadEffect {
    /** Bring the system bars back so the user can leave a book that will not open. */
    data object ShowSystemBars : ReaderLoadEffect

    /** Download chapter [position] from the novel's source. */
    data class DownloadChapter(val position: Int) : ReaderLoadEffect

    /** Re-open the book (it grew by a chapter) at the start of chapter [position]. */
    data class ReopenAt(val position: Int) : ReaderLoadEffect
}

val ReaderPhase.isLoading: Boolean get() = this is ReaderPhase.Loading

/** Progress may only be read from or written to the list while text is really showing. */
val ReaderPhase.isReading: Boolean
    get() = this is ReaderPhase.Reading || this is ReaderPhase.EndOfAvailable

/** Phases that show the book's text (the online ones with an end-of-book card). */
val ReaderPhase.showsText: Boolean
    get() = when (this) {
        ReaderPhase.Loading, ReaderPhase.Reading, ReaderPhase.EndOfAvailable,
        is ReaderPhase.FetchingChapter, is ReaderPhase.ChapterError -> true

        ReaderPhase.Empty, is ReaderPhase.Error -> false
    }

object ReaderMachine {
    val noTextMessage: UIText = UIText.StringResource(R.string.error_could_not_get_text)

    fun reduce(
        phase: ReaderPhase,
        event: ReaderLoadEvent
    ): Transition<ReaderPhase, ReaderLoadEffect> = when (event) {
        ReaderLoadEvent.Open -> Transition(ReaderPhase.Loading)

        // Positioning is idempotent: a late exact re-snap keeps the current phase.
        ReaderLoadEvent.Positioned -> when (phase) {
            ReaderPhase.Loading -> Transition(ReaderPhase.Reading)
            else -> phase.stay()
        }

        is ReaderLoadEvent.Finished -> when {
            !event.receivedAny && phase is ReaderPhase.Loading ->
                Transition(ReaderPhase.Empty, listOf(ReaderLoadEffect.ShowSystemBars))

            else -> phase.stay()
        }

        is ReaderLoadEvent.Failed -> when (phase) {
            ReaderPhase.Loading, ReaderPhase.Reading, ReaderPhase.EndOfAvailable ->
                Transition(ReaderPhase.Error(event.message), listOf(ReaderLoadEffect.ShowSystemBars))

            else -> phase.stay()
        }

        ReaderLoadEvent.ReachedEnd -> when (phase) {
            ReaderPhase.Reading -> Transition(ReaderPhase.EndOfAvailable)
            else -> phase.stay()
        }

        // Scrolling up dismisses an error too: the user chose to keep reading.
        ReaderLoadEvent.LeftEnd -> when (phase) {
            ReaderPhase.EndOfAvailable, is ReaderPhase.ChapterError -> Transition(ReaderPhase.Reading)
            else -> phase.stay()
        }

        // One fetch at a time, and only from the end card or its error.
        is ReaderLoadEvent.FetchChapter -> when (phase) {
            ReaderPhase.EndOfAvailable, is ReaderPhase.ChapterError -> Transition(
                ReaderPhase.FetchingChapter(event.position),
                listOf(ReaderLoadEffect.DownloadChapter(event.position))
            )

            else -> phase.stay()
        }

        ReaderLoadEvent.ChapterFetched -> when (phase) {
            is ReaderPhase.FetchingChapter -> Transition(
                ReaderPhase.Loading,
                listOf(ReaderLoadEffect.ReopenAt(phase.position))
            )

            else -> phase.stay()
        }

        // A late answer for a chapter the user already gave up on changes nothing.
        is ReaderLoadEvent.ChapterFailed -> when {
            phase is ReaderPhase.FetchingChapter && phase.position == event.position ->
                Transition(ReaderPhase.ChapterError(event.position, event.message))

            else -> phase.stay()
        }

        ReaderLoadEvent.BackToSaved -> when (phase) {
            is ReaderPhase.ChapterError -> Transition(ReaderPhase.Reading)
            else -> phase.stay()
        }
    }
}
