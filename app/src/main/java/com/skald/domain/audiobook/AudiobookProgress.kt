/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

import androidx.compose.runtime.Immutable

/**
 * Everything the UI needs to render one book's audiobook card.
 *
 * Like the analysis progress it mirrors, the persisted row is the authority on
 * *state* and this object only refines the counters inside that state. [fraction]
 * is char-weighted across the whole book, so a long chapter moves the bar more
 * than a short one and a nearly-done book reads as nearly-done.
 */
@Immutable
data class AudiobookProgress(
    val bookId: Int,
    val status: AudiobookStatus,
    val completedChapters: Int,
    val chapterCount: Int,

    /** 0-based index of the chapter being rendered, or -1 when none is. */
    val currentChapter: Int = -1,

    /** 0..1 across the whole book. */
    val fraction: Float = 0f,

    /** Real audio duration of the chapters rendered so far, in ms. */
    val durationMs: Long = 0,

    /** Estimated total duration of the whole book at 1.0x, in ms. */
    val estimatedDurationMs: Long = 0,

    /** Bytes written so far (an estimate while rendering, exact when COMPLETE). */
    val writtenBytes: Long = 0,

    /** Estimated total size of the finished audiobook, for the up-front cost. */
    val estimatedBytes: Long = 0,

    val error: String? = null,
    val updatedAt: Long = 0,
    /** The chapter this run was asked to start from. */
    val startChapterIndex: Int = 0,
    /** How many chapters generation stays ahead of playback before pausing; 0 = no cap. */
    val bufferChapters: Int = 0
) {
    val percent: Int get() = (fraction * 100).toInt().coerceIn(0, 100)

    val isGenerating: Boolean get() = status == AudiobookStatus.GENERATING
    val isFinished: Boolean get() = status == AudiobookStatus.COMPLETE

    /**
     * Chapters render in book order, so as soon as one is COMPLETE it is safe
     * to start listening — no need to wait for the whole book, and the
     * remaining chapters keep rendering in the background while it plays.
     */
    val hasPlayableAudio: Boolean get() = completedChapters > 0

    /** A render failure the user can act on (retry) rather than an idle row. */
    val canRetry: Boolean get() = status == AudiobookStatus.FAILED
}