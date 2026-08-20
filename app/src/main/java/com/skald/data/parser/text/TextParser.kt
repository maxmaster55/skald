/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.parser.text

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import com.skald.data.model.file.CachedFile
import com.skald.domain.model.reader.ReaderText

interface TextParser {
    suspend fun parse(cachedFile: CachedFile): List<ReaderText>

    /**
     * Same result as [parse], but emitted incrementally so a caller can start
     * rendering before the whole book has been parsed. Each emission is the
     * full list parsed so far (a growing prefix, never reordered), so the
     * last emission equals what [parse] would have returned.
     *
     * Parsers that cannot easily chunk their format (PDF, FB2, HTML) fall
     * back to emitting the single, fully-parsed result — still correct, just
     * without the incremental benefit.
     */
    fun parseStream(cachedFile: CachedFile): Flow<List<ReaderText>> = flow {
        emit(parse(cachedFile))
    }
}
