/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import com.skald.data.local.dto.HighlightEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface HighlightDao {

    @Upsert
    suspend fun upsert(highlight: HighlightEntity): Long

    @Delete
    suspend fun delete(highlight: HighlightEntity)

    @Query("DELETE FROM HighlightEntity WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM HighlightEntity WHERE bookId = :bookId ORDER BY readerIndex ASC")
    fun observeHighlights(bookId: Int): Flow<List<HighlightEntity>>

    @Query("SELECT * FROM HighlightEntity WHERE bookId = :bookId ORDER BY readerIndex ASC")
    suspend fun getHighlights(bookId: Int): List<HighlightEntity>

    @Query(
        "SELECT * FROM HighlightEntity WHERE bookId = :bookId AND isQuote = 1 " +
            "AND selectedText LIKE '%' || :term || '%' COLLATE NOCASE LIMIT :limit"
    )
    suspend fun searchQuotes(bookId: Int, term: String, limit: Int = 40): List<HighlightEntity>

    @Query("SELECT * FROM HighlightEntity WHERE bookId = :bookId AND isQuote = 1")
    suspend fun getQuotes(bookId: Int): List<HighlightEntity>

    @Query("DELETE FROM HighlightEntity WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: Int)
}
