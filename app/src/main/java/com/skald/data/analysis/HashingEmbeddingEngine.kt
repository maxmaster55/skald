/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis

import com.skald.core.log.logE
import com.skald.domain.analysis.EmbeddingEngine
import com.skald.domain.analysis.Vectors
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ln

/**
 * The always-available engine: hashed n-grams, no model, no download, no wait.
 *
 * It is not a neural embedder and does not pretend to be — it will not connect
 * "church" to "cathedral" the way a sentence encoder does. What it does give is
 * a usable index the moment a book finishes importing, on any phone, offline, at
 * roughly a megabyte of text per second. Word and character n-grams mean it
 * still matches across inflection and misspelling, which is most of what a
 * reader searching their own book actually needs.
 *
 * When the user downloads the sentence-encoder model, [EmbeddingEngineProvider]
 * switches to it and the pipeline re-indexes in the background; this stays as
 * the fallback for everyone who does not.
 */
@Singleton
class HashingEmbeddingEngine @Inject constructor() : EmbeddingEngine {

    override val id: String = "hash-v1-256"
    override val dimension: Int = 256

    override suspend fun isReady(): Boolean = true

    override suspend fun embed(text: String): FloatArray {
        return runCatching {
            val vector = FloatArray(dimension)
            val words = tokenise(text)
            if (words.isEmpty()) return@runCatching vector

            words.forEach { word ->
                add(vector, word, 1f)
                // Character 4-grams: catches "cathedral"/"cathedrals" and typos, and
                // gives short queries something to match on beyond exact words.
                if (word.length > 4) {
                    for (i in 0..word.length - 4) add(vector, word.substring(i, i + 4), 0.35f)
                }
            }
            // Word bigrams carry the little word-order signal this model can hold.
            for (i in 0 until words.size - 1) {
                add(vector, "${words[i]}_${words[i + 1]}", 0.6f)
            }

            // Sublinear scaling, so a chunk that says "church" nine times does not
            // outrank one that is actually about a church.
            for (i in vector.indices) {
                val magnitude = vector[i]
                vector[i] = if (magnitude > 0) ln(1f + magnitude)
                else if (magnitude < 0) -ln(1f - magnitude)
                else 0f
            }
            Vectors.normalise(vector)
        }.getOrElse { e ->
            // Throw rather than return zeros: see EmbeddingFailedException.
            logE(TAG, "Hashing embedding failed: ${e.message}")
            throw com.skald.data.embeddings.EmbeddingFailedException("Hashing embedding failed: ${e.message}", e)
        }
    }

    /** Signed hashing: the sign bit keeps unrelated features from piling up. */
    private fun add(vector: FloatArray, feature: String, weight: Float) {
        val hash = feature.hashCode()
        val bucket = (hash ushr 1) % dimension
        val sign = if (hash and 1 == 0) 1f else -1f
        vector[bucket] += sign * weight
    }

    private fun tokenise(text: String): List<String> =
        SPLIT.split(text.lowercase()).filter { it.length > 1 }

    private companion object {
        private const val TAG = "HashingEmbedding"
        val SPLIT = Regex("[^\\p{L}\\p{N}]+")
    }
}
