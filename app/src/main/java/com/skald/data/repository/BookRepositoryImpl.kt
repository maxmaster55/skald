/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import com.skald.core.CoverImage
import com.skald.core.log.logE
import com.skald.data.local.room.BookDatabase
import com.skald.data.mapper.book.BookMapper
import com.skald.data.mapper.file.FileMapper
import com.skald.data.parser.cover.CoverParser
import com.skald.data.parser.text.TextParser
import com.skald.domain.model.file.File
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.repository.BookRepository
import com.skald.domain.service.FileProvider
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "BookRepository"

@Singleton
class BookRepositoryImpl @Inject constructor(
    private val database: BookDatabase,
    private val bookMapper: BookMapper,
    private val fileMapper: FileMapper,
    private val coverParser: CoverParser,
    private val textParser: TextParser,
    private val fileProvider: FileProvider
) : BookRepository {

    override suspend fun searchBooks(query: String): Result<List<Book>> = runCatching {
        withContext(Dispatchers.IO) {
            database.bookDao.searchBooks(query).map { bookMapper.toBook(it) }
        }
    }

    override suspend fun getBook(bookId: Int): Result<Book> = runCatching {
        withContext(Dispatchers.IO) {
            database.bookDao.findBookById(bookId).let {
                if (it == null) throw NoSuchElementException("Couldn't get book [$bookId].")
                else bookMapper.toBook(it)
            }
        }
    }

    override suspend fun getText(bookId: Int): Result<List<ReaderText>> {
        return withContext(Dispatchers.IO) {
            getBook(bookId)
                .mapCatching { fileProvider.getFileFromBook(it).getOrThrow() }
                .mapCatching { textParser.parse(it) }
        }
    }

    override fun getTextStream(bookId: Int): Flow<List<ReaderText>> = flow {
        val file = getBook(bookId)
            .mapCatching { fileProvider.getFileFromBook(it).getOrThrow() }
            .getOrElse {
                logE(TAG, "Could not resolve file for streamed text: ${it.message}")
                return@flow
            }

        textParser.parseStream(file).collect { chunk ->
            emit(chunk)
        }
    }.flowOn(Dispatchers.IO).catch { e ->
        logE(TAG, "Streamed text parsing failed: ${e.message}")
    }

    override suspend fun getFileFromBook(bookId: Int): Result<File> {
        return withContext(Dispatchers.IO) {
            getBook(bookId)
                .mapCatching { fileProvider.getFileFromBook(it).getOrThrow() }
                .mapCatching { fileMapper.toFile(it) }
        }
    }

    override suspend fun addBook(book: Book): Result<Int> = runCatching {
        withContext(Dispatchers.IO) {
            database.bookDao.insertBook(bookMapper.toBookEntity(book)).toInt()
        }
    }

    override suspend fun updateBook(book: Book): Result<Unit> = runCatching {
        withContext(Dispatchers.IO) {
            database.bookDao.updateBook(bookMapper.toBookEntity(book)).also {
                if (it == 0) throw Exception("Could not update book in database.")
            }
        }
    }

    override suspend fun updateProgress(
        bookId: Int,
        progress: Float,
        scrollIndex: Int,
        scrollOffset: Int
    ): Result<Unit> = runCatching {
        withContext(Dispatchers.IO) {
            database.bookDao.updateProgress(bookId, progress, scrollIndex, scrollOffset).also {
                if (it == 0) throw Exception("Could not update progress in database.")
            }
        }
        Unit
    }

    override suspend fun existsByFilePath(filePath: String): Result<Boolean> = runCatching {
        withContext(Dispatchers.IO) {
            database.bookDao.countByFilePath(filePath) > 0
        }
    }

    override suspend fun deleteBook(book: Book): Result<Unit> = runCatching {
        withContext(Dispatchers.IO) {
            database.bookDao.deleteBook(bookMapper.toBookEntity(book)).also {
                if (it == 0) throw Exception("Could not delete book in database.")
            }
        }
    }

    override suspend fun getDefaultCover(book: Book): Result<CoverImage?> = runCatching {
        return withContext(Dispatchers.IO) {
            fileProvider.getFileFromBook(book).mapCatching {
                coverParser.parse(it)
            }
        }
    }
}
