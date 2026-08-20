/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

/**
 * The generation resume state machine, as pure logic so it is unit-testable
 * without Room.
 *
 * Persisted chapter statuses feed these decisions: anything not COMPLETE is
 * work still to be done. A chapter marked GENERATING is an orphan of a killed
 * process (nobody writes that status and then walks away cleanly), so it is
 * re-rendered; a COMPLETE chapter is skipped. The rule is deliberately one-way
 * — COMPLETE is never rolled back — which is what keeps a restart from
 * re-synthesizing hours of audio it already finished.
 */
object ChapterResume {

    const val CHAPTER_COMPLETE = "COMPLETE"

    /** Is this chapter finished, i.e. safe to skip on a resume? */
    fun isComplete(status: String): Boolean = status == CHAPTER_COMPLETE

    /** The first chapter that still needs rendering, or null when every one is done. */
    fun nextPendingIndex(statuses: List<String>): Int? {
        val index = statuses.indexOfFirst { !isComplete(it) }
        return if (index >= 0) index else null
    }

    /** How many chapters are already rendered, for progress counts. */
    fun countComplete(statuses: List<String>): Int = statuses.count { isComplete(it) }
}