/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.analysis

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Turns text into a vector. The one thing the search stack knows about models.
 *
 * Everything downstream — the chunk index, the similarity search, the RAG
 * retriever — works in float arrays and never learns which engine produced them.
 * Swapping the on-device model, or adding a better one later, is implementing
 * this interface and changing what [id] returns; the stored vectors of the old
 * engine keep their own [id] and are simply ignored rather than corrupting
 * results, and re-indexing happens on its own in the background.
 */
interface EmbeddingEngine {

    /**
     * Identifies the model *and its version*. Stored beside every vector, so a
     * change here invalidates exactly the affected rows and nothing else.
     */
    val id: String

    val dimension: Int

    /** Whether a model download is required before this engine can run. */
    val requiresModel: Boolean get() = false

    suspend fun isReady(): Boolean

    /**
     * The vector for [text], or null when the engine failed on it.
     *
     * Never a zero-filled placeholder: a stored zero vector scores 0 against
     * every query, so the chunk drops out of search, and the index treats it as
     * done, so it is never retried. Null lets the caller skip the row instead.
     * Cancellation is always rethrown, never turned into null.
     */
    suspend fun embed(text: String): FloatArray?

    /**
     * Whether [embed] is being asked to represent a search query or a stored
     * document (a chunk of the novel).
     *
     * Several embedding models are trained with distinct prefixes for the two
     * roles — bge, e5 and nomic-embed all pair "query:" with "passage:" or
     * require an instruction on one side. Getting the role right is worth most
     * of the model's retrieval quality; getting it wrong quietly halves it.
     * Engines that make no such distinction embed both roles the same way.
     */
    enum class TextRole { QUERY, DOCUMENT }

    /** Embed [text] as a search query. Defaults to the document form. */
    suspend fun embedQuery(text: String): FloatArray? = embed(text)

    /** Embed [text] as a stored passage. Defaults to the document form. */
    suspend fun embedDocument(text: String): FloatArray? = embed(text)

    /**
     * One entry per input, in order; null marks a row the engine failed on.
     * Batched by default only for convenience; engines may override to batch
     * properly. One bad row must not cost the rest of the batch.
     */
    suspend fun embedAll(texts: List<String>): List<FloatArray?> = texts.map { embedDocument(it) }

    fun close() = Unit
}

/** Vector arithmetic and the on-disk representation, in one place. */
object Vectors {

    /** Cosine similarity. Both sides are stored normalised, so this is a dot product. */
    fun cosine(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return 0f
        var dot = 0f
        for (i in a.indices) dot += a[i] * b[i]
        return dot
    }

    /** True for a vector that carries no direction (empty, all zero, or not finite). */
    fun isUseless(v: FloatArray?): Boolean =
        v == null || v.isEmpty() || v.none { it != 0f && it.isFinite() }

    fun normalise(v: FloatArray): FloatArray {
        var sum = 0f
        for (x in v) sum += x * x
        val norm = sqrt(sum)
        if (norm == 0f) return v
        for (i in v.indices) v[i] = v[i] / norm
        return v
    }

    fun toBytes(v: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(v.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        v.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    fun fromBytes(bytes: ByteArray): FloatArray {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / Float.SIZE_BYTES) { buffer.getFloat() }
    }
}
