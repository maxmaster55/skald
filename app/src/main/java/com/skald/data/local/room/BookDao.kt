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

    @Query("SELECT * FROM bookentity WHERE id=:id")
    suspend fun findBookById(id: Int): BookEntity?

    @Delete
    suspend fun deleteBook(book: BookEntity): Int

    @Update
    suspend fun updateBook(book: BookEntity): Int

    /** Genres as a JSON string array, matching StringListConverter's format. */
    @Query("UPDATE bookentity SET genres = :genres WHERE id = :bookId")
    suspend fun updateGenres(bookId: Int, genres: String): Int

    /**
     * Writes only the reading position. Whole-row updates from a stale Book
     * snapshot would overwrite columns written concurrently by other
     * features (genres from analysis, cover image).
     */
    @Query(
        """
        UPDATE bookentity
        SET progress = :progress, scrollIndex = :scrollIndex, scrollOffset = :scrollOffset
        WHERE id = :bookId
    """
    )
    suspend fun updateProgress(
        bookId: Int,
        progress: Float,
        scrollIndex: Int,
        scrollOffset: Int
    ): Int

    @Query("SELECT COUNT(*) FROM bookentity WHERE filePath = :filePath")
    suspend fun countByFilePath(filePath: String): Int
}
