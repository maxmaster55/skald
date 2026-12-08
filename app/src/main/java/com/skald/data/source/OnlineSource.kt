/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.source

import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter

/**
 * One online catalog (e.g. Project Gutenberg) browsable through the
 * [com.skald.domain.repository.OnlineSourceRepository].
 *
 * Implementations must do network work on Dispatchers.IO and surface failures
 * through [Result] — never by throwing past the repository layer.
 */
interface OnlineSource {

    /** Unique id of this source, referenced from persisted selections and UI pickers. */
    val id: String

    /** Human-readable display name for the picker UI. */
    val name: String

    /** False while the source lacks user-supplied credentials (see [SourceKeys]). */
    val isEnabled: Boolean get() = true

    suspend fun search(query: String): Result<List<OnlineBook>>

    suspend fun popular(): Result<List<OnlineBook>>

    /**
     * Popular books under [topic] (a genre / subject tag), used to build
     * recommendations from the local library's reading tastes.
     */
    suspend fun searchByTopic(topic: String): List<OnlineBook>

    suspend fun chapters(book: OnlineBook): Result<List<OnlineChapter>>

    /** Full plain-text content of [book], ready for import into the library. */
    suspend fun textOf(book: OnlineBook): Result<String>

    /**
     * Plain text of one [chapter]. Default falls back to the whole-book text
     * (right for single-file sources like Gutenberg); page-per-chapter novel
     * sources override this with a targeted fetch.
     */
    suspend fun chapterContent(book: OnlineBook, chapter: OnlineChapter): Result<String> =
        textOf(book)
}
