/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

/**
 * One chapter's render, sentence by sentence.
 *
 * A single bad sentence is skipped, as live playback does; a chapter only
 * fails when the engine is gone, keeps failing, or produced (almost) nothing.
 * Only [ChapterRender.Rendered] may be published as a COMPLETE chapter.
 */
sealed interface ChapterRender {
    data class Rendering(
        val sentences: Int = 0,
        val failedSentences: Int = 0,
        val consecutiveFailures: Int = 0,
        val samples: Long = 0
    ) : ChapterRender

    data class Rendered(val samples: Long) : ChapterRender
    data class Failed(val reason: ChapterFailure) : ChapterRender
}

enum class ChapterFailure {
    /** The engine was unloaded under us; every later sentence would fail too. */
    ENGINE_UNLOADED,
    REPEATED_FAILURES,
    MOSTLY_FAILED,
    NO_AUDIO
}

sealed interface ChapterRenderEvent {
    data class SentenceRendered(val samples: Long) : ChapterRenderEvent
    data class SentenceFailed(val engineReady: Boolean) : ChapterRenderEvent
    data object Finished : ChapterRenderEvent
}

object ChapterRenderMachine {
    const val MAX_CONSECUTIVE_FAILURES = 3

    fun reduce(state: ChapterRender, event: ChapterRenderEvent): ChapterRender {
        if (state !is ChapterRender.Rendering) return state
        return when (event) {
            is ChapterRenderEvent.SentenceRendered -> state.copy(
                sentences = state.sentences + 1,
                consecutiveFailures = 0,
                samples = state.samples + event.samples
            )

            is ChapterRenderEvent.SentenceFailed -> {
                val next = state.copy(
                    sentences = state.sentences + 1,
                    failedSentences = state.failedSentences + 1,
                    consecutiveFailures = state.consecutiveFailures + 1
                )
                when {
                    !event.engineReady -> ChapterRender.Failed(ChapterFailure.ENGINE_UNLOADED)
                    next.consecutiveFailures >= MAX_CONSECUTIVE_FAILURES ->
                        ChapterRender.Failed(ChapterFailure.REPEATED_FAILURES)
                    else -> next
                }
            }

            ChapterRenderEvent.Finished -> when {
                state.samples == 0L -> ChapterRender.Failed(ChapterFailure.NO_AUDIO)
                state.failedSentences * 2 > state.sentences -> ChapterRender.Failed(ChapterFailure.MOSTLY_FAILED)
                else -> ChapterRender.Rendered(state.samples)
            }
        }
    }
}
