/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.book

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.repository.BookRepository
import javax.inject.Inject

private const val TAG = "GetText"

class GetTextUseCase @Inject constructor(
    private val bookRepository: BookRepository
) {

    suspend operator fun invoke(bookId: Int): List<ReaderText> {
        logI(TAG, "Getting text from: [$bookId].")
        if (bookId == -1) return emptyList()

        bookRepository.getText(bookId).mapCatching { readerText ->
            if (
                readerText.filterIsInstance<ReaderText.Text>().isEmpty() ||
                readerText.filterIsInstance<ReaderText.Chapter>().isEmpty()
            ) {
                throw Exception("ReaderText is empty.")
            }

            readerText
        }.fold(
            onSuccess = {
                logI(TAG, "Successfully loaded text from [$bookId] with markdown.")
                return it
            },
            onFailure = {
                logE(TAG, "Could not load text with exception: ${it.message}")
                return emptyList()
            }
        )
    }

    /**
     * Streamed counterpart to [invoke]: emits the book's text as a growing
     * prefix so the reader can render as soon as the first chapter/chunk is
     * ready instead of waiting for the whole book to parse. The final
     * emission is equivalent to what [invoke] would have returned.
     */
    fun stream(bookId: Int): Flow<List<ReaderText>> {
        logI(TAG, "Getting streamed text from: [$bookId].")
        if (bookId == -1) return emptyFlow()

        return bookRepository.getTextStream(bookId).map { readerText ->
            readerText
        }
    }
}
