/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.playback

/** The block narration has made audible, in reader-list terms. */
data class ListeningPosition(
    val bookId: Int,
    val blockIndex: Int,
    val chapterIndex: Int,
    val progress: Float
)

/**
 * Decides when the audible position is written to the book row.
 *
 * Every block change would be a database write per sentence; never writing
 * loses screen-off listening when the process dies. So: write at most every
 * [intervalMs] while playing, and at once on a chapter change or when
 * playback stops being audible (pause, sleep timer, stop, end, error).
 */
class ListeningPositionTracker(
    private val now: () -> Long,
    private val intervalMs: Long = DEFAULT_INTERVAL_MS
) {
    private var pending: ListeningPosition? = null
    private var lastSaved: ListeningPosition? = null
    private var lastSavedAt: Long = 0

    /**
     * Feed the latest audible [position] (null when nothing is audible) and
     * whether narration is still [playing]. Returns the position to write now,
     * or null when nothing is due.
     */
    @Synchronized
    fun onUpdate(position: ListeningPosition?, playing: Boolean): ListeningPosition? {
        if (position != null && position != lastSaved) pending = position
        val candidate = pending ?: return null
        val due = !playing ||
            candidate.bookId != lastSaved?.bookId ||
            candidate.chapterIndex != lastSaved?.chapterIndex ||
            now() - lastSavedAt >= intervalMs
        return if (due) markSaved(candidate) else null
    }

    /** The unsaved position, if any, for stop and teardown paths. */
    @Synchronized
    fun flush(): ListeningPosition? = pending?.let(::markSaved)

    private fun markSaved(position: ListeningPosition): ListeningPosition {
        pending = null
        lastSaved = position
        lastSavedAt = now()
        return position
    }

    companion object {
        const val DEFAULT_INTERVAL_MS = 10_000L
    }
}
