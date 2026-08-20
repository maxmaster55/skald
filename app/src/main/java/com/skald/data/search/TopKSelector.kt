/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.search

import com.skald.domain.analysis.Vectors
import java.util.PriorityQueue

/**
 * Running top-k of (chunkId, cosine similarity) over a stream of vectors.
 *
 * The search loop reads a novel's vectors a page at a time and pushes each one
 * through here; the selector keeps only the [limit] best so the whole book never
 * sits in memory at once. Extracted from the search engine so the selection logic
 * can be unit-tested without a device or a database.
 */
class TopKSelector(private val limit: Int) {

    private val best = PriorityQueue<Pair<Long, Float>>(compareBy { it.second })

    /** Score [vector] against [query] and keep it if it makes the cut. */
    fun add(chunkId: Long, vector: FloatArray, query: FloatArray) {
        add(chunkId, Vectors.cosine(query, vector))
    }

    /** Keep [similarity] if it makes the cut. */
    fun add(chunkId: Long, similarity: Float) {
        if (limit <= 0) return
        if (best.size < limit) {
            best.add(chunkId to similarity)
        } else if (similarity > (best.peek()?.second ?: 0f)) {
            best.poll()
            best.add(chunkId to similarity)
        }
    }

    /** The kept entries, best first. */
    fun result(): List<Pair<Long, Float>> = best.sortedByDescending { it.second }
}
