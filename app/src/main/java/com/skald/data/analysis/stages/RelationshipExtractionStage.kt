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

        val mentions = entityDao.getEntities(context.bookId)
            .flatMap { entity -> entityDao.getMentions(context.bookId, entity.id) }
        if (mentions.isEmpty()) {
            report(StageProgress(0, 0))
            return
        }

        val byChunk = mentions.groupBy { it.chunkId }
        report(StageProgress(0, byChunk.size))

        // Pair key is ordered low-id-first so (A,B) and (B,A) are one edge.
        val weights = HashMap<Pair<Long, Long>, Int>()
        val evidence = HashMap<Pair<Long, Long>, Long>()

        byChunk.entries.forEachIndexed { index, (chunkId, inChunk) ->
            coroutineContext.ensureActive()
            val ids = inChunk.map { it.entityId }.distinct().sorted()
            for (i in ids.indices) {
                for (j in i + 1 until ids.size) {
                    val key = ids[i] to ids[j]
                    weights[key] = (weights[key] ?: 0) + 1
                    evidence.putIfAbsent(key, chunkId)
                }
            }
            if (index % 50 == 0) report(StageProgress(index, byChunk.size))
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

        report(StageProgress(byChunk.size, byChunk.size))
    }
}
