/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.repository

import kotlinx.coroutines.flow.Flow
import com.skald.core.CoverImage
import com.skald.domain.model.file.File
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText

interface BookRepository {
    /** Books whose title matches [query], each with [Book.lastOpened] from its latest history entry. */
    suspend fun searchBooks(
        query: String
    ): Result<List<Book>>

    suspend fun getBook(
        bookId: Int
    ): Result<Book>

    suspend fun getText(
        bookId: Int
    ): Result<List<ReaderText>>

    /**
     * Same content as [getText], but emitted incrementally as chapters (or,
     * for formats without chapter boundaries, chunks) are parsed, so a
     * caller can render the book before the whole file has been read.
     * Each emission is the full text parsed so far; the last emission is
     * equivalent to what [getText] would have returned. Emits nothing on
     * failure.
     */
    fun getTextStream(
        bookId: Int
    ): Flow<List<ReaderText>>

    suspend fun getFileFromBook(
        bookId: Int
    ): Result<File>

    /** Inserts the book and returns its new id, so the caller can act on it. */
    suspend fun addBook(
        book: Book
    ): Result<Int>

    suspend fun updateBook(
        book: Book
    ): Result<Unit>

    suspend fun deleteBook(
        book: Book
    ): Result<Unit>

    suspend fun getDefaultCover(
        book: Book
    ): Result<CoverImage?>
}
