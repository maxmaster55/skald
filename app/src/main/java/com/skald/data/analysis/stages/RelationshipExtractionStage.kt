/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import com.skald.data.analysis.AnalysisContext
import com.skald.data.local.dto.EntityRelationshipEntity
import com.skald.domain.analysis.AnalysisStageRunner
import com.skald.domain.analysis.StageProgress
import com.skald.domain.model.analysis.AnalysisStage
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * Links characters by who shares a passage with whom.
 *
 * Co-occurrence is a crude definition of a relationship and an honest one: it
 * says two people are in scenes together and how often, which is exactly what
 * "which chapters contain arguments between the main characters" needs to narrow
 * down before retrieval reads the passages. It costs one pass over chunks that
 * are already in memory and no model call at all — a language model asked to
 * name every relationship in a novel would be minutes of inference for a result
 * the search layer would then use as a filter anyway.
 *
 * The [kind] column exists so a later pass can replace CO_OCCURRENCE with
 * something specific ("brother", "rival") without touching this schema.
 */
class RelationshipExtractionStage : AnalysisStageRunner<AnalysisContext> {

    override val stage = AnalysisStage.RELATIONSHIP_EXTRACTION

    /** Below this, two names sharing a passage is coincidence. */
    private val minimumSharedPassages = 2

    override suspend fun run(context: AnalysisContext, report: suspend (StageProgress) -> Unit) {
        val entityDao = context.database.novelEntityDao
        entityDao.deleteRelationships(context.bookId)

        val chunkIds = context.database.chunkDao.getChunkIds(context.bookId)
        val weights = HashMap<Pair<Long, Long>, Int>()
        val evidence = HashMap<Pair<Long, Long>, Long>()

        report(StageProgress(0, chunkIds.size))

        // One query for every chunk's mentions instead of one query per chunk —
        // a long novel can have thousands of chunks, and Room round-trips add up.
        val mentionsByChunk = entityDao.getMentionsForBook(context.bookId)
            .groupBy { it.chunkId }

        for ((i, chunkId) in chunkIds.withIndex()) {
            coroutineContext.ensureActive()
            val mentions = mentionsByChunk[chunkId].orEmpty()
            val entityIds = mentions.map { it.entityId }.distinct().sorted()
            for (j in entityIds.indices) {
                for (k in j + 1 until entityIds.size) {
                    val key = entityIds[j] to entityIds[k]
                    weights[key] = (weights[key] ?: 0) + 1
                    evidence.putIfAbsent(key, chunkId)
                }
            }
            if (i % 50 == 0) report(StageProgress(i, chunkIds.size))
        }

        entityDao.insertRelationships(
            weights
                .filter { it.value >= minimumSharedPassages }
                .map { (pair, weight) ->
                    EntityRelationshipEntity(
                        bookId = context.bookId,
                        sourceEntityId = pair.first,
                        targetEntityId = pair.second,
                        kind = "CO_OCCURRENCE",
                        weight = weight,
                        evidenceChunkId = evidence[pair]
                    )
                }
        )

        report(StageProgress(weights.size, weights.size))
    }
}
