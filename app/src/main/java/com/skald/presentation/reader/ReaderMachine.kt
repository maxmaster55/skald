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

    /** Parsing finished without producing any text. */
    data object Empty : ReaderPhase

    data class Error(val message: UIText) : ReaderPhase
}

sealed interface ReaderLoadEvent {
    data object Open : ReaderLoadEvent

    /** The first screen of text has been scrolled to its position. */
    data object Positioned : ReaderLoadEvent

    /** Parsing ended; [receivedAny] is false when the book yielded no text. */
    data class Finished(val receivedAny: Boolean) : ReaderLoadEvent

    data class Failed(val message: UIText) : ReaderLoadEvent
}

sealed interface ReaderLoadEffect {
    /** Bring the system bars back so the user can leave a book that will not open. */
    data object ShowSystemBars : ReaderLoadEffect
}

val ReaderPhase.isLoading: Boolean get() = this is ReaderPhase.Loading

/** Progress may only be read from or written to the list while text is really showing. */
val ReaderPhase.isReading: Boolean get() = this is ReaderPhase.Reading

object ReaderMachine {
    val noTextMessage: UIText = UIText.StringResource(R.string.error_could_not_get_text)

    fun reduce(
        phase: ReaderPhase,
        event: ReaderLoadEvent
    ): Transition<ReaderPhase, ReaderLoadEffect> = when (event) {
        ReaderLoadEvent.Open -> Transition(ReaderPhase.Loading)

        // Positioning is idempotent: a late exact re-snap keeps reading.
        ReaderLoadEvent.Positioned -> when (phase) {
            ReaderPhase.Loading, ReaderPhase.Reading -> Transition(ReaderPhase.Reading)
            ReaderPhase.Empty, is ReaderPhase.Error -> phase.stay()
        }

        is ReaderLoadEvent.Finished -> when {
            !event.receivedAny && phase is ReaderPhase.Loading ->
                Transition(ReaderPhase.Empty, listOf(ReaderLoadEffect.ShowSystemBars))

            else -> phase.stay()
        }

        is ReaderLoadEvent.Failed -> when (phase) {
            ReaderPhase.Loading, ReaderPhase.Reading ->
                Transition(ReaderPhase.Error(event.message), listOf(ReaderLoadEffect.ShowSystemBars))

            ReaderPhase.Empty, is ReaderPhase.Error -> phase.stay()
        }
    }
}
