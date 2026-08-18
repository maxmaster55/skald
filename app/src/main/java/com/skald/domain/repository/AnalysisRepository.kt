/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.repository

import com.skald.domain.model.analysis.AnalysisProgress
import com.skald.domain.model.analysis.BookChapter
import com.skald.domain.model.analysis.EntityRelationship
import com.skald.domain.model.analysis.Highlight
import com.skald.domain.model.analysis.NovelEntity
import kotlinx.coroutines.flow.Flow

/**
 * Everything the UI needs from the analysis side, and nothing about how it is
 * produced.
 *
 * View models talk to this and never to the database, the analyzer or the
 * service. That is what keeps analysis out of Compose: a screen observes
 * [observeChapters] and [observeProgress] and re-renders; whether the rows came
 * from a run that finished last week or one happening right now is not its
 * problem.
 */
interface AnalysisRepository {

    fun observeProgress(bookId: Int): Flow<AnalysisProgress?>

    suspend fun getProgress(bookId: Int): AnalysisProgress?

    /** Queue a book for analysis, resuming rather than restarting where possible. */
    fun requestAnalysis(bookId: Int, force: Boolean = false)

    /** Resume everything left unfinished by a previous process. Called at startup. */
    fun resumeUnfinished()

    /** Stop the analysis of one book, leaving any other queued books alone. */
    fun cancelAnalysis(bookId: Int)

    /**
     * Whether the optional sentence-embedding model is on the device. Search
     * works without it — lexically — so this gates an offer, not the feature.
     */
    fun isSemanticSearchModelInstalled(): Boolean

    fun downloadSemanticSearchModel()

    fun observeChapters(bookId: Int): Flow<List<BookChapter>>

    suspend fun getChapters(bookId: Int): List<BookChapter>

    suspend fun getEntities(bookId: Int): List<NovelEntity>

    suspend fun getRelationships(bookId: Int): List<EntityRelationship>

    /** Discard every derived row for a book. Used when the book itself is deleted. */
    suspend fun clearAnalysis(bookId: Int)

    /* ---- highlights ---- */

    fun observeHighlights(bookId: Int): Flow<List<Highlight>>

    suspend fun saveHighlight(highlight: Highlight): Long

    suspend fun deleteHighlight(id: Long)

    suspend fun getQuotes(bookId: Int): List<Highlight>
}
