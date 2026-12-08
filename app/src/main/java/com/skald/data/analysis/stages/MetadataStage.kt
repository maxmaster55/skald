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
import com.skald.data.metadata.MetadataSource
import com.skald.data.tts.TtsPreferences
import com.skald.domain.analysis.AnalysisStageRunner
import com.skald.domain.analysis.StageProgress
import com.skald.domain.model.analysis.AnalysisStage
import com.skald.domain.repository.BookRepository
import com.skald.domain.service.CoverImageHandler
import kotlinx.coroutines.flow.first

private const val TAG = "MetadataLookup"

/**
 * Fills in a novel's cover and blurb from multiple metadata sources.
 *
 * Only ever fills gaps. A cover embedded in the EPUB, a description the file
 * carried, or anything the user typed themselves is left exactly as it is —
 * automatic enrichment that overwrites a user's own edit is a bug, not a
 * feature, and there is no undo for it. That single rule is what makes running
 * this without asking safe.
 *
 * Sources are queried in parallel and the best-scoring candidate wins.
 * A wrong cover is worse than no cover, so the relevance threshold is strict.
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

        // Single unified search across all sources; best candidate wins.
        val bestMatch = search.searchBest(book.title, author).getOrNull()

        if (bestMatch == null) {
            logD(TAG, "[${book.id}] no confident match for \"${book.title}\"")
            report(StageProgress(1, 1))
            return
        }

        var description: String? = null
        // Only fetch a cover when the book has none: a book that only lacked a
        // blurb must keep its embedded or user-picked cover.
        val coverUrl: String? = bestMatch.coverUrl.takeIf { needsCover }
        val matchedTitle = bestMatch.title

        // Fetch description from Open Library if the match came from there.
        if (needsDescription && bestMatch.source == MetadataSource.OPEN_LIBRARY) {
            description = search.description(bestMatch.sourceId)
                .getOrNull()?.takeIf { it.isNotBlank() }
        }
        // AniList descriptions are already on the candidate but not yet plumbed;
        // for now we only fetch OL descriptions. AniList blurbs can be added later.

        val coverUri = coverUrl?.let { url ->
            search.fetchCover(url)
                .mapCatching { bitmap -> coverImageHandler.saveCover(bitmap).getOrThrow() }
                .map { file -> file.toUri() }
                .getOrNull()
        }

        if (description == null && coverUri == null) {
            report(StageProgress(1, 1))
            return
        }

        // Re-read rather than reusing the snapshot the run started with: the
        // reader updates progress constantly, and writing a stale copy back here
        // would roll the user's position backwards.
        val current = bookRepository.getBook(book.id).getOrNull()
        current?.let { bookRepository.updateBook(
            it.copy(
                // Existing values win, including ones the user set while
                // this stage was running.
                description = it.description?.takeIf { d -> d.isNotBlank() } ?: description,
                coverImage = it.coverImage ?: coverUri
            )
        ) }
        // A cover appeared meanwhile (user pick), or the book is gone: don't
        // leave our download on disk.
        if (coverUri != null && (current == null || current.coverImage != null)) {
            coverImageHandler.deleteCover(coverUri)
        }

        logD(TAG, "[${book.id}] matched \"$matchedTitle\" (${bestMatch.source}) cover=${coverUri != null}")
        report(StageProgress(1, 1, matchedTitle))
    }
}
