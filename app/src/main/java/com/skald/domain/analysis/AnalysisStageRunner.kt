/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.analysis

import com.skald.domain.model.analysis.AnalysisStage

/** What a running stage tells the world about itself. */
data class StageProgress(
    val completedItems: Int,
    val totalItems: Int,
    val currentItem: String? = null
)

/**
 * One step of the pipeline.
 *
 * The orchestrator owns ordering, persistence, cancellation and retry; a runner
 * owns nothing but its own work. That split is what makes the unfinished
 * stages — entity extraction, image discovery — cheap to add later: write a
 * runner, register it, and it inherits resumability and progress reporting for
 * free.
 *
 * Two rules a runner must honour:
 *
 *  - **Report often.** Call `report` per item, not per stage, or a long stage
 *    looks hung and cannot resume from the middle.
 *  - **Be re-entrant.** [run] may be called again after a crash partway
 *    through. Skip work that is already persisted rather than duplicating it.
 */
interface AnalysisStageRunner<C> {

    val stage: AnalysisStage

    /**
     * False when the stage cannot run right now — a model is not downloaded, or
     * the feature is not implemented yet. It is then marked SKIPPED and the
     * pipeline moves on rather than stalling.
     */
    suspend fun isAvailable(context: C): Boolean = true

    suspend fun run(context: C, report: suspend (StageProgress) -> Unit)
}
