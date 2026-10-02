/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import com.skald.core.log.logE
import com.skald.data.embeddings.EmbeddingFailedException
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
        // This stage runs in a long-lived foreground service and must remain
        // stable after HOME or screen-off. Interactive search keeps its own
        // GPU-capable MediaPipe instance through the provider's default policy.
        val engine = embeddings.engine(EmbeddingEngineProvider.Use.BACKGROUND_ANALYSIS)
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

        // Chunks are fetched and embedded in id order, so each fetch can
        // continue after the last batch instead of re-probing every earlier
        // chunk's LEFT JOIN miss. A resumed run starts from the beginning and
        // still skips everything already embedded, via the join itself.
        var lastId = -1L
        var failed = 0
        while (true) {
            coroutineContext.ensureActive()

            val batch = chunkDao.getUnembeddedChunks(context.bookId, engine.id, batchSize, lastId)
            if (batch.isEmpty()) break

            // One suspend call per DB batch. Engines that can push several rows
            // through the model per invocation (the TFLite export is shaped
            // [4, seq]) do so here; the rest fall back to their sequential
            // default. Cancellation surfaces between embeddings either way, so
            // Stop stays responsive without giving up the batching.
            val startedAt = System.currentTimeMillis()
            val vectors = try {
                engine.embedAll(batch.map { it.text })
            } catch (failure: EmbeddingFailedException) {
                // Nothing is written for a batch the engine could not embed: an
                // all-zero vector used to be stored instead, counted as done and
                // never retried, and it matched every query equally. Leaving the
                // rows unembedded means the next run picks them up again.
                logE("EmbeddingStage", "Batch after chunk $lastId not embedded: ${failure.message}")
                failed += batch.size
                lastId = batch.last().id
                continue
            }
            if (vectors.size != batch.size) {
                error("Embedder returned ${vectors.size} vectors for ${batch.size} chunks")
            }
            // Timed per batch because "indexing pauses when the screen goes off"
            // has two very different causes with the same symptom: an
            // accelerator that stops servicing a background process, or the OS
            // freezing the thread outright. Elapsed time against wall-clock
            // tells them apart — a frozen thread shows one enormous gap, a
            // stalled backend shows every batch slowing together.
            android.util.Log.i(
                "SkaldEmbedPace",
                "engine=${engine.id} chars=${batch.sumOf { it.text.length }} " +
                    "ms=${System.currentTimeMillis() - startedAt} done=$done/$total"
            )

            chunkDao.upsertEmbeddings(
                batch.zip(vectors) { chunk, vector ->
                    EmbeddingEntity(
                        chunkId = chunk.id,
                        bookId = context.bookId,
                        model = engine.id,
                        dimension = vector.size,
                        vector = Vectors.toBytes(vector)
                    )
                }
            )

            lastId = batch.last().id
            done += batch.size
            report(
                StageProgress(
                    completedItems = done,
                    totalItems = total,
                    currentItem = "Chapter ${batch.first().chapterIndex + 1}"
                )
            )
        }

        // A stage that embedded nothing must not be recorded as done, or the
        // book would never be retried. Partial failures still finish: their
        // chunks stay unembedded and the next analysis pass fills them in.
        if (failed > 0 && done == 0) {
            error("Embedding failed for all $failed chunks")
        }

        report(StageProgress(total, total))
    }
}
