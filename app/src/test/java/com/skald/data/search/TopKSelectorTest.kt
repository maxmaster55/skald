/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.search

import com.skald.domain.analysis.Vectors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TopKSelectorTest {

    private fun vector(vararg values: Float): FloatArray = Vectors.normalise(values.copyOf())

    @Test
    fun `returns the k most similar ids, best first`() {
        val query = vector(1f, 0f, 0f)
        val selector = TopKSelector(limit = 2)

        // Chunk 2 is most similar, chunk 3 least.
        selector.add(1, vector(0.5f, 0.5f, 0.5f), query)
        selector.add(2, vector(0.9f, 0.1f, 0f), query)
        selector.add(3, vector(0f, 1f, 0f), query)

        val result = selector.result()
        assertEquals(listOf(2L, 1L), result.map { it.first })
        assertTrue(result.first().second > result.last().second)
    }

    @Test
    fun `keeps only the top k when more candidates arrive`() {
        val query = vector(1f, 0f, 0f)
        val selector = TopKSelector(limit = 3)

        for (id in 1L..20L) {
            val similarity = 1f / (id + 1f) // decreasing similarity
            selector.add(id, similarity)
        }

        val result = selector.result()
        assertEquals(3, result.size)
        // The earliest (most similar) ids won; a later, worse one never displaced them.
        assertEquals(listOf(1L, 2L, 3L), result.map { it.first })
    }

    @Test
    fun `zero limit keeps nothing`() {
        val selector = TopKSelector(limit = 0)
        selector.add(1, 0.9f)
        assertTrue(selector.result().isEmpty())
    }

    @Test
    fun `empty input produces no result`() {
        assertTrue(TopKSelector(limit = 4).result().isEmpty())
    }

    @Test
    fun `cosine similarity orders a vector against itself highest`() {
        val v = vector(1f, 2f, 3f, 4f)
        val query = vector(0f, 0f, 1f, 0f)
        val selector = TopKSelector(limit = 2)
        selector.add(1, v, v)
        selector.add(2, v, query)
        selector.add(3, vector(0f, 0f, -1f, 0f), query)

        val result = selector.result()
        assertEquals(1L, result.first().first)
        assertEquals(1f, result.first().second, 1e-6f)
    }
}
