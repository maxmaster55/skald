/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import com.skald.data.analysis.AnalysisContext
import com.skald.domain.analysis.AnalysisStageRunner
import com.skald.domain.analysis.StageProgress
import com.skald.domain.model.analysis.AnalysisStage

/**
 * Parses the book once and records its size.
 *
 * Nothing is written but the totals — the point of the stage is to fail early and
 * loudly on a file that cannot be read, before five later stages each discover
 * the same thing separately, and to warm the parse the rest of the run shares.
 */
class TextExtractionStage : AnalysisStageRunner<AnalysisContext> {

    override val stage = AnalysisStage.TEXT_EXTRACTION

    override suspend fun run(context: AnalysisContext, report: suspend (StageProgress) -> Unit) {
        report(StageProgress(0, 1, context.book.title))

        val paragraphs = context.paragraphs()
        if (paragraphs.isEmpty()) {
            throw IllegalStateException("No text could be extracted from this book.")
        }

        report(StageProgress(1, 1, context.book.title))
    }
}
