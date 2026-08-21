/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.skald.data.local.dto.ChatMessageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatMessageDao {

    @Insert
    suspend fun insert(message: ChatMessageEntity): Long

    @Query("SELECT * FROM ChatMessageEntity WHERE bookId = :bookId ORDER BY createdAt ASC, id ASC")
    fun observeForBook(bookId: Int): Flow<List<ChatMessageEntity>>

    @Query("DELETE FROM ChatMessageEntity WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: Int)

    @Query("DELETE FROM ChatMessageEntity WHERE id = :messageId")
    suspend fun deleteById(messageId: Long)
}
