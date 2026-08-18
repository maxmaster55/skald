/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import com.skald.core.log.logD
import com.skald.data.analysis.AnalysisContext
import com.skald.data.images.CharacterImageSearch
import com.skald.data.tts.TtsPreferences
import com.skald.domain.analysis.AnalysisStageRunner
import com.skald.domain.analysis.StageProgress
import com.skald.domain.model.analysis.AnalysisStage
import com.skald.domain.model.analysis.ImageStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlin.coroutines.coroutineContext

private const val TAG = "ImageDiscovery"

/**
 * Finds a representative picture for the characters worth having one.
 *
 * The only stage that touches the network, and it is built to be the least
 * important thing in the pipeline:
 *
 *  - It is opt-in, and off unless the user turned it on.
 *  - It only considers MAIN and IMPORTANT characters. Searching for every
 *    walk-on part would be dozens of requests for people with no portrait
 *    anywhere, which is rude to the API and useless to the reader.
 *  - A failure never propagates. One character's network error marks that
 *    character and moves on; the novel's analysis still completes, because a
 *    missing picture is not a reason to lose a chapter index.
 *  - Offline is a *wait*, not a failure. The stage returns without marking
 *    anything, so the next run picks it up with nothing lost.
 *
 * Results are permanent per character: FOUND and NONE are both terminal, so
 * reopening a book never re-searches. Only FAILED is retried.
 */
class ImageDiscoveryStage(
    private val search: CharacterImageSearch,
    private val preferences: TtsPreferences
) : AnalysisStageRunner<AnalysisContext> {

    override val stage = AnalysisStage.IMAGE_DISCOVERY

    override suspend fun isAvailable(context: AnalysisContext): Boolean =
        runCatching { preferences.characterImages.first() }.getOrDefault(false)

    override suspend fun run(context: AnalysisContext, report: suspend (StageProgress) -> Unit) {
        val dao = context.database.novelEntityDao
        val pending = dao.getCharactersNeedingImages(context.bookId)
        if (pending.isEmpty()) {
            report(StageProgress(0, 0))
            return
        }

        // Offline is not a failure. Leaving every row untouched means the stage
        // simply has not happened yet, and a later run finds the same work.
        if (!search.isOnline()) {
            logD(TAG, "offline, deferring ${pending.size} character image searches")
            report(StageProgress(0, pending.size, "Waiting for a connection"))
            return
        }

        val author = context.book.author.getAsString().orEmpty()
        report(StageProgress(0, pending.size, "Finding character images"))

        pending.forEachIndexed { index, character ->
            coroutineContext.ensureActive()

            val query = search.buildQuery(character.name, context.book.title, author)
            val result = search.search(query)

            val best = result.getOrNull()
                ?.let { search.rank(it, character.name, context.book.title) }
                ?.firstOrNull()

            val status = when {
                result.isFailure -> ImageStatus.FAILED
                best == null -> ImageStatus.NONE
                else -> ImageStatus.FOUND
            }

            dao.setImage(
                id = character.id,
                imageUrl = best?.imageUrl,
                sourceUrl = best?.sourceUrl,
                sourceName = best?.sourceName,
                thumbnailUrl = best?.thumbnailUrl,
                searchedAt = System.currentTimeMillis(),
                status = status.name,
                userSelected = false
            )

            report(
                StageProgress(
                    completedItems = index + 1,
                    totalItems = pending.size,
                    currentItem = "Finding character images"
                )
            )

            // Spacing the requests out: this is someone else's free API and a
            // burst of them from one device is exactly what gets clients blocked.
            if (index < pending.lastIndex) delay(REQUEST_SPACING_MS)
        }

        report(StageProgress(pending.size, pending.size, "Finding character images"))
    }

    private companion object {
        const val REQUEST_SPACING_MS = 400L
    }
}
