/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.use_case.book

import androidx.core.net.toUri
import com.skald.core.CoverImage
import com.skald.core.log.logE
import com.skald.core.log.logI
import com.skald.core.log.logW
import com.skald.domain.model.library.Book
import com.skald.domain.repository.AnalysisRepository
import com.skald.domain.repository.BookRepository
import com.skald.domain.service.CoverImageHandler
import javax.inject.Inject

private const val TAG = "AddBook"

class AddBookUseCase @Inject constructor(
    private val bookRepository: BookRepository,
    private val analysisRepository: AnalysisRepository,
    private val coverImageHandler: CoverImageHandler
) {

    suspend operator fun invoke(book: Book, coverImage: CoverImage?) {
        // The same file can be queued twice (double tap, overlapping imports);
        // a second row would show up as a duplicate in the library. A failed
        // lookup is treated as "not present" so a DB hiccup can't block imports.
        if (bookRepository.existsByFilePath(book.filePath).getOrDefault(false)) {
            logW(TAG, "Skipping [${book.title}], a book with the same file path already exists.")
            return
        }

        logI(TAG, "Inserting [${book.title}].")

        val coverImageUri = coverImage?.let { coverImage ->
            coverImageHandler.saveCover(coverImage).fold(
                onSuccess = {
                    logI(TAG, "Successfully saved cover image of [${book.title}].")
                    it.toUri()
                },
                onFailure = {
                    logW(TAG, "Could not save cover image with error: ${it.message}")
                    null
                }
            )
        }

        bookRepository.addBook(book = book.copy(coverImage = coverImageUri)).fold(
            onSuccess = { bookId ->
                logI(TAG, "Successfully inserted [${book.title}].")
                // Import is the trigger for the whole analysis pipeline. The
                // request only queues work on a foreground service, so a large
                // import stays as responsive as it was before.
                analysisRepository.requestAnalysis(bookId)
            },
            onFailure = {
                logE(TAG, "Could not insert [${book.title}] with error: ${it.message}")
            }
        )
    }
}