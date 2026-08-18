/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import androidx.core.net.toUri
import com.skald.core.log.logD
import com.skald.data.analysis.AnalysisContext
import com.skald.data.metadata.BookMetadataSearch
import com.skald.data.tts.TtsPreferences
import com.skald.domain.analysis.AnalysisStageRunner
import com.skald.domain.analysis.StageProgress
import com.skald.domain.model.analysis.AnalysisStage
import com.skald.domain.repository.BookRepository
import com.skald.domain.service.CoverImageHandler
import kotlinx.coroutines.flow.first

private const val TAG = "MetadataLookup"

/**
 * Fills in a novel's cover and blurb from Open Library.
 *
 * Only ever fills gaps. A cover embedded in the EPUB, a description the file
 * carried, or anything the user typed themselves is left exactly as it is —
 * automatic enrichment that overwrites a user's own edit is a bug, not a
 * feature, and there is no undo for it. That single rule is what makes running
 * this without asking safe.
 *
 * Like image discovery, a failure here is contained: no cover is a cosmetic
 * disappointment, not a reason to abandon the chapter index, and being offline
 * is a wait rather than a failure so a later run picks it up.
 */
class MetadataStage(
    private val search: BookMetadataSearch,
    private val bookRepository: BookRepository,
    private val coverImageHandler: CoverImageHandler,
    private val preferences: TtsPreferences
) : AnalysisStageRunner<AnalysisContext> {

    override val stage = AnalysisStage.METADATA_LOOKUP

    override suspend fun isAvailable(context: AnalysisContext): Boolean =
        runCatching { preferences.onlineMetadata.first() }.getOrDefault(true)

    override suspend fun run(context: AnalysisContext, report: suspend (StageProgress) -> Unit) {
        val book = context.book
        val needsCover = book.coverImage == null
        val needsDescription = book.description.isNullOrBlank()

        if (!needsCover && !needsDescription) {
            logD(TAG, "[${book.id}] already has a cover and a blurb")
            report(StageProgress(1, 1))
            return
        }

        if (!search.isOnline()) {
            logD(TAG, "offline, deferring metadata lookup")
            report(StageProgress(0, 1, "Waiting for a connection"))
            return
        }

        report(StageProgress(0, 1, "Looking up book details"))

        val author = book.author.getAsString().orEmpty()
        val match = search.search(book.title, author)
            .getOrNull()
            ?.let { search.rank(it, book.title, author) }
            ?.firstOrNull()

        if (match == null) {
            logD(TAG, "[${book.id}] no confident match for \"${book.title}\"")
            report(StageProgress(1, 1))
            return
        }

        val description = if (needsDescription) {
            search.description(match.workKey).getOrNull()?.takeIf { it.isNotBlank() }
        } else null

        val coverUri = if (needsCover && match.coverUrl != null) {
            search.fetchCover(match.coverUrl!!)
                .mapCatching { bitmap -> coverImageHandler.saveCover(bitmap).getOrThrow() }
                .map { file -> file.toUri() }
                .getOrNull()
        } else null

        if (description == null && coverUri == null) {
            report(StageProgress(1, 1))
            return
        }

        // Re-read rather than reusing the snapshot the run started with: the
        // reader updates progress constantly, and writing a stale copy back here
        // would roll the user's position backwards.
        val current = bookRepository.getBook(book.id).getOrNull() ?: book
        bookRepository.updateBook(
            current.copy(
                description = description ?: current.description,
                coverImage = coverUri ?: current.coverImage
            )
        )

        logD(TAG, "[${book.id}] matched \"${match.title}\" cover=${coverUri != null}")
        report(StageProgress(1, 1, match.title))
    }
}
