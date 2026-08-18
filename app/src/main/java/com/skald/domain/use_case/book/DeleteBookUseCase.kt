/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.book

import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.core.log.logW
import com.skald.domain.model.library.Book
import com.skald.domain.repository.AnalysisRepository
import com.skald.domain.repository.BookRepository
import com.skald.domain.repository.HistoryRepository
import com.skald.domain.service.CoverImageHandler
import javax.inject.Inject

private const val TAG = "DeleteBook"

class DeleteBookUseCase @Inject constructor(
    private val bookRepository: BookRepository,
    private val historyRepository: HistoryRepository,
    private val analysisRepository: AnalysisRepository,
    private val coverImageHandler: CoverImageHandler
) {

    suspend operator fun invoke(book: Book) {
        logI(TAG, "Deleting [${book.title}].")

        // Deleting cover image
        book.coverImage?.let { coverImageHandler.deleteCover(it) }?.onFailure {
            logW(TAG, "Could not delete cover image with error: ${it.message}")
        }

        // Deleting history
        historyRepository.deleteHistoryForBook(bookId = book.id).onFailure {
            logW(TAG, "Could not delete history for [${book.title}] with error: ${it.message}")
        }

        // Deleting chapters, chunks, embeddings, entities and highlights. None
        // of these are reachable once the book is gone, and a novel's worth of
        // vectors is real storage to leave behind.
        runCatching { analysisRepository.clearAnalysis(book.id) }.onFailure {
            logW(TAG, "Could not delete analysis for [${book.title}]: ${it.message}")
        }

        // Deleting book
        bookRepository.deleteBook(book).fold(
            onSuccess = {
                logI(TAG, "Successfully deleted [${book.title}].")
            },
            onFailure = {
                logE(TAG, "Could not delete [${book.title}] with error: ${it.message}")
            }
        )
    }
}