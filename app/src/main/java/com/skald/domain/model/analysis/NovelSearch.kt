/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.model.analysis

import androidx.compose.runtime.Immutable

/** The filter chips above the results list. */
enum class SearchFilter { ALL, CHAPTERS, PASSAGES, CHARACTERS, EVENTS, QUOTES, LOCATIONS }

/** What a hit points at, which decides the icon and the tap target. */
enum class SearchResultType { CHAPTER, PASSAGE, CHARACTER, EVENT, QUOTE, LOCATION }

/**
 * One row in the results list.
 *
 * Carries everything needed both to render the row and to jump into the reader:
 * [readerIndex] is the reader's own list position, so tapping a result is the
 * same operation as tapping a chapter, no re-search required.
 */
@Immutable
data class SearchResult(
    val type: SearchResultType,
    val title: String,
    val snippet: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val readerIndex: Int,
    val startOffset: Int = -1,
    val endOffset: Int = -1,
    /** Characters mentioned in this passage, for the "Character(s)" line. */
    val characters: List<String> = emptyList(),
    val score: Float = 0f,
    /** True when the row was found by meaning rather than by literal words. */
    val semantic: Boolean = false,
    val entityId: Long = -1,
    val chunkId: Long = -1
)

/** The answer half of the search screen, when the user asked a question. */
@Immutable
data class RagAnswer(
    val question: String,
    val answer: String,
    val sources: List<SearchResult> = emptyList(),
    val answered: Boolean = true
)
