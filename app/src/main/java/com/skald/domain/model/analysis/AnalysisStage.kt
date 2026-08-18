/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.model.analysis

/**
 * The ordered stages a novel goes through after import.
 *
 * The order here *is* the pipeline order — [next] walks it — so inserting a new
 * stage is a matter of putting it in the right place in this enum and writing an
 * [com.skald.domain.analysis.AnalysisStageRunner] for it. Stages that have no
 * runner yet are skipped rather than blocking the ones after them, which is what
 * lets the later character/entity/image work land incrementally.
 */
enum class AnalysisStage {
    IMPORT,

    /**
     * Cover and blurb looked up online. Placed here because it needs only the
     * title and author, so it fills the library card in before the slow work of
     * reading the book even starts.
     */
    METADATA_LOOKUP,

    TEXT_EXTRACTION,
    CHAPTER_DETECTION,
    CHARACTER_EXTRACTION,
    ENTITY_EXTRACTION,
    RELATIONSHIP_EXTRACTION,
    EMBEDDING,
    IMAGE_DISCOVERY,
    COMPLETE;

    val next: AnalysisStage?
        get() = entries.getOrNull(ordinal + 1)

    companion object {
        /** Every stage that actually does work, in pipeline order. */
        val pipeline: List<AnalysisStage> = entries.filter { it != COMPLETE }
    }
}

/** Lifecycle of one stage, persisted so an interrupted run can resume. */
enum class AnalysisStatus {
    PENDING,
    RUNNING,
    DONE,
    /** Ran, but had nothing to do (no model installed, feature not implemented yet). */
    SKIPPED,
    FAILED,
    CANCELLED
}
