/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.novel_search

import androidx.compose.runtime.Immutable
import com.skald.domain.model.analysis.AnalysisProgress
import com.skald.domain.model.analysis.RagAnswer
import com.skald.domain.model.analysis.SearchFilter
import com.skald.domain.model.analysis.NovelEntity
import com.skald.domain.model.analysis.SearchResult
import com.skald.domain.model.library.Book

@Immutable
data class NovelSearchState(
    val book: Book = Book.default,
    val query: String = "",
    val filter: SearchFilter = SearchFilter.ALL,
    val results: List<SearchResult> = emptyList(),
    val searching: Boolean = false,

    /** Populated only when the user explicitly asked a question. */
    val answer: RagAnswer? = null,
    val answering: Boolean = false,
    val canAsk: Boolean = false,
    /** False while search is lexical-only because the encoder is not downloaded. */
    val semanticModelInstalled: Boolean = true,

    val progress: AnalysisProgress? = null,

    /**
     * The novel's cast, shown when there is no query.
     *
     * An empty search box used to be a sentence of instructions. Characters are
     * the thing readers most often open this screen to look up, and showing them
     * unprompted turns a blank page into the feature's own index.
     */
    val characters: List<NovelEntity> = emptyList()
)
