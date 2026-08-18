/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.repository

import com.skald.core.CoverImage
import com.skald.domain.model.file.File
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText

interface BookRepository {
    suspend fun searchBooks(
        query: String
    ): Result<List<Book>>

    suspend fun getBook(
        bookId: Int
    ): Result<Book>

    suspend fun getText(
        bookId: Int
    ): Result<List<ReaderText>>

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