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
import com.skald.domain.analysis.EmbeddingEngine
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
class EmbeddingStage internal constructor(
    private val engineSource: () -> EmbeddingEngine,
    /** Small enough that a cancelled run loses almost nothing. */
    private val batchSize: Int = DEFAULT_BATCH_SIZE
) : AnalysisStageRunner<AnalysisContext> {

    constructor(embeddings: EmbeddingEngineProvider) : this(
        // This stage runs in a long-lived foreground service and must remain
        // stable after HOME or screen-off. Interactive search keeps its own
        // GPU-capable MediaPipe instance through the provider's default policy.
        { embeddings.engine(EmbeddingEngineProvider.Use.BACKGROUND_ANALYSIS) }
    )

    override val stage = AnalysisStage.EMBEDDING

    override suspend fun run(context: AnalysisContext, report: suspend (StageProgress) -> Unit) {
        val engine = engineSource()
        if (!engine.isReady()) {
            report(StageProgress(0, 0, "Embedding model unavailable"))
            return
        }

        val chunkDao = context.database.chunkDao
        chunkDao.deleteStaleEmbeddings(context.bookId, engine.id)
        // Older builds stored a zero vector for a failed embed, which scores 0
        // against every query and also counted as "done", so it was never
        // retried. Dropping them makes those chunks unembedded again.
        chunkDao.deleteUselessEmbeddings(context.bookId)

        val total = chunkDao.countChunks(context.bookId)
        var done = min(chunkDao.countEmbeddings(context.bookId, engine.id), total)
        report(StageProgress(done, total))

        // Up to two passes. Rows the engine fails on are skipped, not stored,
        // so the first pass leaves them unembedded; the second retries them
        // once (most failures are transient: an isolate timeout, a closing
        // engine). A row that fails twice stays unembedded rather than looping
        // forever, and is retried by the next run of this stage.
        var embeddedThisRun = 0
        var failed = 0
        for (pass in 1..MAX_PASSES) {
            failed = 0
            // Keyset on chunk id: unique, and assigned in reading order.
            var lastId = 0L
            while (true) {
                coroutineContext.ensureActive()

                val batch = chunkDao.getUnembeddedChunks(context.bookId, engine.id, batchSize, lastId)
                if (batch.isEmpty()) break
                lastId = batch.last().id

                // One suspend call per DB batch. Engines that can push several
                // rows through the model per invocation (the TFLite export is
                // shaped [4, seq]) do so here; the rest fall back to their
                // sequential default.
                val startedAt = System.currentTimeMillis()
                val vectors = engine.embedAll(batch.map { it.text })
                if (vectors.size != batch.size) {
                    error("Embedder returned ${vectors.size} vectors for ${batch.size} chunks")
                }

                var batchFailures = 0
                val rows = batch.zip(vectors).mapNotNull { (chunk, vector) ->
                    if (vector == null) {
                        batchFailures++
                        return@mapNotNull null
                    }
                    // Degenerate content (no tokens) gives a direction-less
                    // vector. Not a failure worth a retry pass, but not worth
                    // storing either: it can never match a query.
                    if (Vectors.isUseless(vector)) return@mapNotNull null
                    EmbeddingEntity(
                        chunkId = chunk.id,
                        bookId = context.bookId,
                        model = engine.id,
                        dimension = vector.size,
                        vector = Vectors.toBytes(vector)
                    )
                }
                if (rows.isNotEmpty()) chunkDao.upsertEmbeddings(rows)
                failed += batchFailures
                embeddedThisRun += rows.size
                done = min(done + rows.size, total)

                // Timed per batch because "indexing pauses when the screen goes
                // off" has two very different causes with the same symptom: an
                // accelerator that stops servicing a background process, or the
                // OS freezing the thread outright.
                runCatching {
                    android.util.Log.i(
                        "SkaldEmbedPace",
                        "engine=${engine.id} chars=${batch.sumOf { it.text.length }} " +
                            "ms=${System.currentTimeMillis() - startedAt} done=$done/$total failed=$failed"
                    )
                }
                report(
                    StageProgress(
                        completedItems = done,
                        totalItems = total,
                        currentItem = "Chapter ${batch.first().chapterIndex + 1}"
                    )
                )
            }
            if (failed == 0) break
        }

        // An engine that produced nothing at all is broken (or was released
        // under us), not a book with a few bad rows: fail the stage so it is
        // not recorded DONE with an empty index.
        if (failed > 0 && embeddedThisRun == 0) {
            error("Embedding failed for all $failed remaining chunks")
        }

        // The real count, so a partial index is visible instead of a fake total.
        report(StageProgress(done, total))
    }

    internal companion object {
        const val DEFAULT_BATCH_SIZE = 24
        const val MAX_PASSES = 2
    }
}
