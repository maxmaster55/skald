/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.model.analysis

import androidx.compose.runtime.Immutable

/**
 * What the pipeline is doing to one book, right now.
 *
 * This is persisted rather than held in memory: the analysis outlives the reader
 * screen, the service and — because each stage checkpoints — the process itself.
 * Everything the UI shows ("Characters: 42/87", "Stage: Character analysis",
 * "48%") comes from this one record.
 */
@Immutable
data class AnalysisProgress(
    val bookId: Int,
    val bookTitle: String = "",
    val stage: AnalysisStage = AnalysisStage.IMPORT,
    val status: AnalysisStatus = AnalysisStatus.PENDING,

    /** Human-readable name of the item being worked on, e.g. a chapter title. */
    val currentItem: String? = null,
    val completedItems: Int = 0,
    val totalItems: Int = 0,

    val error: String? = null,
    /** How many times this book's analysis has been retried after a failure. */
    val attempt: Int = 0,
    val updatedAt: Long = 0L
) {
    /** 0..1 across the whole pipeline, not just the current stage. */
    val fraction: Float
        get() {
            if (status == AnalysisStatus.DONE && stage == AnalysisStage.COMPLETE) return 1f
            val stages = AnalysisStage.pipeline.size.toFloat()
            val withinStage = if (totalItems > 0) {
                (completedItems.toFloat() / totalItems).coerceIn(0f, 1f)
            } else 0f
            return ((stage.ordinal + withinStage) / stages).coerceIn(0f, 1f)
        }

    val percent: Int get() = (fraction * 100).toInt()

    val isRunning: Boolean get() = status == AnalysisStatus.RUNNING

    val isFinished: Boolean
        get() = stage == AnalysisStage.COMPLETE && status == AnalysisStatus.DONE

    val canRetry: Boolean get() = status == AnalysisStatus.FAILED
}
