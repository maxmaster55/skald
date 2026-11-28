/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.plugin

import com.skald.domain.model.reader.ReaderText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Text filter plugins applied to book text. Display filters rewrite what the
 * reader shows (and so what TTS reads); speech filters only change what TTS
 * says. Both fall back to the unchanged text when a plugin fails.
 */
interface TextFilters {

    /**
     * [text] with the display filters applied. Keeps the item count and the
     * position of every non-text item, so saved reading positions stay valid.
     */
    suspend fun forDisplay(bookId: Int, text: List<ReaderText>): List<ReaderText>

    /**
     * Progressive [forDisplay] for the reader: emits [text] with more of it
     * filtered each time, nearest [focusIndex] first, and nothing when no
     * filter applies. Plugins are slow on big books, so the reader shows the
     * raw text at once and swaps filtered paragraphs in as they finish.
     */
    fun forDisplayUpdates(bookId: Int, text: List<ReaderText>, focusIndex: Int): Flow<List<ReaderText>>

    /**
     * One utterance as TTS should speak it. With [includeDisplay] the display
     * filters run first, for text that may not have been display-filtered yet
     * (display filters are idempotent: cleanup, glossary).
     */
    suspend fun forSpeech(bookId: Int, text: String, includeDisplay: Boolean = false): String

    companion object {
        val NONE = object : TextFilters {
            override suspend fun forDisplay(bookId: Int, text: List<ReaderText>) = text
            override fun forDisplayUpdates(bookId: Int, text: List<ReaderText>, focusIndex: Int) =
                emptyFlow<List<ReaderText>>()
            override suspend fun forSpeech(bookId: Int, text: String, includeDisplay: Boolean) = text
        }
    }
}
