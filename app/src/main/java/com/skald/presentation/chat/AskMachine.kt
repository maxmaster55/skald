/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.chat

import androidx.compose.runtime.Immutable
import com.skald.presentation.core.Transition
import com.skald.presentation.core.stay

/** Whether an answer model is on the phone. Passages are shown either way. */
@Immutable
sealed interface AnswerModel {
    data object Checking : AnswerModel
    data object Installed : AnswerModel
    data object Missing : AnswerModel
}

/** The one question in flight, if any. See docs/state-machines.md. */
@Immutable
sealed interface AskTurn {
    data object Idle : AskTurn

    /** [question] is being answered; a second one waits until this lands. */
    data class Thinking(val question: String) : AskTurn

    /** The answer stopped; [question] is kept so Try again can re-ask it. */
    data class Failed(val question: String, val message: String) : AskTurn
}

sealed interface AskEvent {
    data class Send(val question: String) : AskEvent
    data object Answered : AskEvent
    data class Failed(val message: String) : AskEvent
    data object Retry : AskEvent

    /** The book changed or the thread was cleared: any turn in flight is abandoned. */
    data object Abandon : AskEvent
}

sealed interface AskEffect {
    data class Ask(val question: String) : AskEffect
}

object AskMachine {
    fun reduce(turn: AskTurn, event: AskEvent): Transition<AskTurn, AskEffect> = when (event) {
        is AskEvent.Send -> when {
            event.question.isBlank() || turn is AskTurn.Thinking -> turn.stay()
            else -> ask(event.question)
        }
        AskEvent.Answered -> if (turn is AskTurn.Thinking) Transition(AskTurn.Idle) else turn.stay()
        is AskEvent.Failed -> if (turn is AskTurn.Thinking) {
            Transition(AskTurn.Failed(turn.question, event.message))
        } else {
            turn.stay()
        }
        AskEvent.Retry -> if (turn is AskTurn.Failed) ask(turn.question) else turn.stay()
        AskEvent.Abandon -> Transition(AskTurn.Idle)
    }

    private fun ask(question: String) = Transition(AskTurn.Thinking(question), listOf(AskEffect.Ask(question)))
}

/** The designed Ask states, derived for the screen's exhaustive `when`. */
@Immutable
sealed interface AskScreen {
    data object Empty : AskScreen
    data object Content : AskScreen
    data object Thinking : AskScreen
    data class Error(val message: String) : AskScreen
}

fun askScreen(turn: AskTurn, messageCount: Int): AskScreen = when (turn) {
    is AskTurn.Thinking -> AskScreen.Thinking
    is AskTurn.Failed -> AskScreen.Error(turn.message)
    AskTurn.Idle -> if (messageCount == 0) AskScreen.Empty else AskScreen.Content
}
