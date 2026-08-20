/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.skald.data.local.dto.EntityMentionEntity
import com.skald.data.local.dto.EntityRelationshipEntity
import com.skald.data.local.dto.NovelEntityEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface NovelEntityDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntities(entities: List<NovelEntityEntity>): List<Long>

    @Query("SELECT * FROM NovelEntityEntity WHERE bookId = :bookId ORDER BY mentionCount DESC")
    suspend fun getEntities(bookId: Int): List<NovelEntityEntity>

    @Query("SELECT * FROM NovelEntityEntity WHERE bookId = :bookId ORDER BY mentionCount DESC")
    fun observeEntities(bookId: Int): Flow<List<NovelEntityEntity>>

    @Query(
        "SELECT * FROM NovelEntityEntity WHERE bookId = :bookId AND type = :type " +
            "ORDER BY mentionCount DESC"
    )
    suspend fun getEntitiesOfType(bookId: Int, type: String): List<NovelEntityEntity>

    @Query("SELECT COUNT(*) FROM NovelEntityEntity WHERE bookId = :bookId AND type = :type")
    suspend fun countEntitiesOfType(bookId: Int, type: String): Int

    @Query("DELETE FROM NovelEntityEntity WHERE bookId = :bookId")
    suspend fun deleteEntities(bookId: Int)

    @Query("SELECT * FROM NovelEntityEntity WHERE id = :id")
    suspend fun getEntity(id: Long): NovelEntityEntity?

    @Query("SELECT * FROM NovelEntityEntity WHERE id = :id")
    fun observeEntity(id: Long): Flow<NovelEntityEntity?>

    @Query("UPDATE NovelEntityEntity SET importance = :importance WHERE id = :id")
    suspend fun setImportance(id: Long, importance: String)

    /**
     * Characters worth an image search: important enough to have one, not
     * already searched, and never overwriting a picture the user chose.
     * FAILED is included so a network failure retries on the next run.
     */
    @Query(
        "SELECT * FROM NovelEntityEntity WHERE bookId = :bookId AND type = 'CHARACTER' " +
            "AND importance IN ('MAIN', 'IMPORTANT') AND imageUserSelected = 0 " +
            "AND imageStatus IN ('PENDING', 'FAILED') ORDER BY mentionCount DESC"
    )
    suspend fun getCharactersNeedingImages(bookId: Int): List<NovelEntityEntity>

    @Query(
        "UPDATE NovelEntityEntity SET imageUrl = :imageUrl, imageSourceUrl = :sourceUrl, " +
            "imageSourceName = :sourceName, imageThumbnailUrl = :thumbnailUrl, " +
            "imageSearchedAt = :searchedAt, imageStatus = :status, " +
            "imageUserSelected = :userSelected WHERE id = :id"
    )
    suspend fun setImage(
        id: Long,
        imageUrl: String?,
        sourceUrl: String?,
        sourceName: String?,
        thumbnailUrl: String?,
        searchedAt: Long,
        status: String,
        userSelected: Boolean
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMentions(mentions: List<EntityMentionEntity>)

    @Query("SELECT * FROM EntityMentionEntity WHERE bookId = :bookId AND entityId = :entityId")
    suspend fun getMentions(bookId: Int, entityId: Long): List<EntityMentionEntity>

    @Query("SELECT * FROM EntityMentionEntity WHERE bookId = :bookId AND chunkId IN (:chunkIds)")
    suspend fun getMentionsForChunks(bookId: Int, chunkIds: List<Long>): List<EntityMentionEntity>

    /** All mentions for a book in one query — avoids an IN(:chunkIds) list large enough to hit SQLite's variable limit. */
    @Query("SELECT * FROM EntityMentionEntity WHERE bookId = :bookId")
    suspend fun getMentionsForBook(bookId: Int): List<EntityMentionEntity>

    @Query("DELETE FROM EntityMentionEntity WHERE bookId = :bookId")
    suspend fun deleteMentions(bookId: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRelationships(relationships: List<EntityRelationshipEntity>)

    @Query(
        "SELECT * FROM EntityRelationshipEntity WHERE bookId = :bookId " +
            "ORDER BY weight DESC LIMIT :limit"
    )
    suspend fun getRelationships(bookId: Int, limit: Int = 200): List<EntityRelationshipEntity>

    @Query(
        "SELECT * FROM EntityRelationshipEntity WHERE bookId = :bookId " +
            "AND (sourceEntityId = :entityId OR targetEntityId = :entityId) ORDER BY weight DESC"
    )
    suspend fun getRelationshipsFor(bookId: Int, entityId: Long): List<EntityRelationshipEntity>

    @Query("DELETE FROM EntityRelationshipEntity WHERE bookId = :bookId")
    suspend fun deleteRelationships(bookId: Int)
}
