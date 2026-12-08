/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.skald.data.local.dto.BookEntity
import com.skald.data.local.dto.BookWithLastOpened

@Dao
interface BookDao {
    /** Returns the new row id, which for this table is the book's id. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBook(
        book: BookEntity
    ): Long

    @Query(
        """
        SELECT * FROM bookentity
        WHERE LOWER(title) LIKE '%' || LOWER(:query) || '%'
    """
    )
    suspend fun searchBooks(query: String): List<BookEntity>

    /**
     * [searchBooks] with each book's latest history time, in one query. The LEFT JOIN keeps the
     * outer scan on bookentity, so order and filter match [searchBooks].
     */
    @Query(
        """
        SELECT b.*, h.lastOpened AS lastOpened FROM bookentity AS b
        LEFT JOIN (
            SELECT bookId, MAX(time) AS lastOpened FROM historyentity GROUP BY bookId
        ) AS h ON h.bookId = b.id
        WHERE LOWER(b.title) LIKE '%' || LOWER(:query) || '%'
    """
    )
    suspend fun searchBooksWithLastOpened(query: String): List<BookWithLastOpened>

    @Query("SELECT * FROM bookentity WHERE id=:id")
    suspend fun findBookById(id: Int): BookEntity?

    @Delete
    suspend fun deleteBook(book: BookEntity): Int

    @Update
    suspend fun updateBook(book: BookEntity): Int

    /** Genres as a JSON string array, matching StringListConverter's format. */
    @Query("UPDATE bookentity SET genres = :genres WHERE id = :bookId")
    suspend fun updateGenres(bookId: Int, genres: String): Int
}