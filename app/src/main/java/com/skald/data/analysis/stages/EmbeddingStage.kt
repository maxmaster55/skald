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
import kotlin.math.min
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
        done = min(done, total)
        report(StageProgress(done, total))

        while (true) {
            coroutineContext.ensureActive()

            val batch = chunkDao.getUnembeddedChunks(context.bookId, engine.id, batchSize)
            if (batch.isEmpty()) break

            // Embedded one at a time rather than through embedAll, which runs the
            // whole batch back to back: Stop then waits for 24 embeddings before
            // anything checks it, which on a phone is long enough that the user
            // presses it again thinking it did not register.
            val embedded = batch.map { chunk ->
                coroutineContext.ensureActive()
                // Timed per chunk, not per batch. A batch of 24 on a large model
                // can take minutes, so batch-level timing produces no data at all
                // during the window being investigated — which is exactly what
                // happened on the first attempt at measuring this.
                val startedAt = System.currentTimeMillis()
                val vector = engine.embed(chunk.text)
                android.util.Log.i(
                    "SkaldEmbedPace",
                    "engine=${engine.id} chars=${chunk.text.length} " +
                        "ms=${System.currentTimeMillis() - startedAt} done=$done/$total"
                )
                chunk to vector
            }
            // Timed per batch because "indexing pauses when the screen goes off"
            // has two very different causes with the same symptom: an
            // accelerator that stops servicing a background process, or the OS
            // freezing the thread outright. Elapsed time against wall-clock
            // tells them apart — a frozen thread shows one enormous gap, a
            // stalled backend shows every batch slowing together.

            chunkDao.upsertEmbeddings(
                embedded.map { (chunk, vector) ->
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