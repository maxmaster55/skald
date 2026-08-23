/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.repository

import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import kotlinx.coroutines.flow.Flow

/**
 * Browsing and searching the online source catalogs.
 *
 * Implementations must do network work on Dispatchers.IO and surface failures
 * through [Result] — never by throwing past the UI layer.
 */
interface OnlineSourceRepository {

    /** All registered source ids, for the picker UI. */
    val sources: List<String>

    fun search(sourceId: String, query: String): Flow<Result<List<OnlineBook>>>

    /**
     * Searches every id in [sourceIds] at once and merges the hits.
     *
     * A dead or slow catalog must not sink the others, so per-source failures
     * are dropped; failure is only reported when every source failed.
     */
    fun searchAcross(sourceIds: List<String>, query: String): Flow<Result<List<OnlineBook>>>

    /** Catalog front page per source (popular / featured). */
    fun popular(sourceId: String): Flow<Result<List<OnlineBook>>>

    /**
     * Books matching [topics] (the reader's most-read genres), querying the
     * topics in order until one yields results. Success with an empty list
     * means no topic matched anything.
     */
    fun recommended(sourceId: String, topics: List<String>): Flow<Result<List<OnlineBook>>>

    suspend fun chapters(book: OnlineBook): Result<List<OnlineChapter>>

    /** Text of one chapter; see [OnlineSource.chapterContent]. */
    suspend fun chapterContent(book: OnlineBook, chapter: OnlineChapter): Result<String>

    /**
     * Downloads [book] into local storage and inserts it as a normal library
     * book (so analysis, TTS and reading all work unchanged). Emits progress
     * 0..1. The returned id is the new BookEntity id.
     */
    fun downloadToLibrary(
        book: OnlineBook,
        onProgress: (Float) -> Unit
    ): Flow<Result<Int>>
}
