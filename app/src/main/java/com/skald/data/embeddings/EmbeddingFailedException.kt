/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.embeddings

/**
 * An embedding engine could not produce a vector for the text it was given.
 *
 * Engines used to answer a failure with an all-zero vector. That looked like a
 * success to the indexer, so the chunk was stored, counted as done and never
 * retried, and a zero vector then sat in the index scoring 0 against every
 * query. Throwing instead lets the caller decide not to store anything, which
 * leaves the chunk un-embedded and eligible for the next indexing pass.
 *
 * Cancellation is never wrapped in this: a cancelled caller sees the
 * CancellationException itself.
 */
class EmbeddingFailedException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)
