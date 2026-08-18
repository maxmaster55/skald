/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import com.skald.data.analysis.AnalysisContext
import com.skald.data.analysis.EmbeddingEngineProvider
import com.skald.data.local.dto.EmbeddingEntity
import com.skald.domain.analysis.AnalysisStageRunner
import com.skald.domain.analysis.StageProgress
import com.skald.domain.analysis.Vectors
import com.skald.domain.model.analysis.AnalysisStage
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * Generates and stores a vector per chunk.
 *
 * The longest stage in the pipeline and the one most likely to be interrupted,
 * so it never trusts its own previous run: each batch is fetched by asking the
 * database for chunks that have *no vector for the active engine*, and written
 * before the next batch is fetched. Killing the app mid-book and reopening it
 * resumes at the first unembedded chunk, and switching embedding models is the
 * same operation — the new engine's id matches nothing, so every chunk looks
 * unembedded and the book re-indexes on its own.
 *
 * Vectors from superseded models are deleted rather than left to rot, since a
 * novel's worth of stale float arrays is real storage on a phone.
 */
class EmbeddingStage(
    private val embeddings: EmbeddingEngineProvider
) : AnalysisStageRunner<AnalysisContext> {

    override val stage = AnalysisStage.EMBEDDING

    /** Small enough that a cancelled run loses almost nothing. */
    private val batchSize = 24

    override suspend fun run(context: AnalysisContext, report: suspend (StageProgress) -> Unit) {
        val engine = embeddings.engine()
        if (!engine.isReady()) {
            report(StageProgress(0, 0, "Embedding model unavailable"))
            return
        }

        val chunkDao = context.database.chunkDao
        chunkDao.deleteStaleEmbeddings(context.bookId, engine.id)

        val total = chunkDao.countChunks(context.bookId)
        var done = chunkDao.countEmbeddings(context.bookId, engine.id)
        report(StageProgress(done, total))

        while (true) {
            coroutineContext.ensureActive()

            val batch = chunkDao.getUnembeddedChunks(context.bookId, engine.id, batchSize)
            if (batch.isEmpty()) break

            val vectors = engine.embedAll(batch.map { it.text })
            chunkDao.upsertEmbeddings(
                batch.mapIndexed { index, chunk ->
                    val vector = vectors.getOrElse(index) { FloatArray(engine.dimension) }
                    EmbeddingEntity(
                        chunkId = chunk.id,
                        bookId = context.bookId,
                        model = engine.id,
                        dimension = vector.size,
                        vector = Vectors.toBytes(vector)
                    )
                }
            )

            done += batch.size
            report(
                StageProgress(
                    completedItems = done,
                    totalItems = total,
                    currentItem = "Chapter ${batch.first().chapterIndex + 1}"
                )
            )
        }

        report(StageProgress(total, total))
    }
}
