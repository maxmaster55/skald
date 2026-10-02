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
import androidx.room.Upsert
import com.skald.data.local.dto.ChunkEntity
import com.skald.data.local.dto.EmbeddingEntity

@Dao
interface ChunkDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChunks(chunks: List<ChunkEntity>): List<Long>

    /**
     * Every chunk in reading order. Ordered by offset rather than `index`
     * because books analysed before the index became book-wide numbered it
     * from 0 in every chapter, which interleaved the chapters here.
     */
    @Query("SELECT * FROM ChunkEntity WHERE bookId = :bookId ORDER BY startOffset ASC")
    suspend fun getChunks(bookId: Int): List<ChunkEntity>

    @Query("SELECT * FROM ChunkEntity WHERE id IN (:ids)")
    suspend fun getChunksByIds(ids: List<Long>): List<ChunkEntity>

    @Query("SELECT * FROM ChunkEntity WHERE bookId = :bookId AND chapterId = :chapterId ORDER BY startOffset ASC")
    suspend fun getChunksForChapter(bookId: Int, chapterId: Long): List<ChunkEntity>

    @Query("SELECT COUNT(*) FROM ChunkEntity WHERE bookId = :bookId")
    suspend fun countChunks(bookId: Int): Int

    /**
     * Literal-match candidates. Deliberately a cheap `LIKE` sweep rather than an
     * FTS table: a novel is a few thousand chunks, SQLite scans that in single
     * digit milliseconds, and the real ranking happens in Kotlin where it can be
     * fused with the vector scores.
     */
    @Query(
        "SELECT * FROM ChunkEntity WHERE bookId = :bookId AND text LIKE '%' || :term || '%' " +
            "COLLATE NOCASE LIMIT :limit"
    )
    suspend fun findChunksMatching(bookId: Int, term: String, limit: Int = 120): List<ChunkEntity>

    @Query("DELETE FROM ChunkEntity WHERE bookId = :bookId")
    suspend fun deleteChunks(bookId: Int)

    /* ---- embeddings ---- */

    @Upsert
    suspend fun upsertEmbeddings(embeddings: List<EmbeddingEntity>)

    /**
     * Read in pages so a large book's vectors never all sit in memory at once;
     * the search loop keeps only the running top-k. Keyset pagination on
     * chunkId rather than LIMIT/OFFSET: an OFFSET page re-walks every row
     * before it, so scanning a whole book cost O(pages²) index steps.
     */
    @Query(
        "SELECT * FROM EmbeddingEntity WHERE bookId = :bookId AND model = :model " +
            "AND chunkId > :afterChunkId ORDER BY chunkId ASC LIMIT :limit"
    )
    suspend fun getEmbeddingPage(
        bookId: Int,
        model: String,
        limit: Int,
        afterChunkId: Long
    ): List<EmbeddingEntity>

    @Query("SELECT COUNT(*) FROM EmbeddingEntity WHERE bookId = :bookId AND model = :model")
    suspend fun countEmbeddings(bookId: Int, model: String): Int

    /**
     * Chunks with no vector for this model yet — the resume point of EMBEDDING.
     *
     * [afterId] continues a scan past the batches already embedded (they are
     * processed in id order), so fetching batch N does not re-probe the LEFT
     * JOIN for the batches before it. A resumed run starts from -1 and still
     * skips everything already embedded, via the join itself.
     *
     * Paged by id, not `index`: the index used to restart at 0 in every
     * chapter, so "index > last" skipped every other chapter's chunks at that
     * position and most of a long book was never embedded. Ids are assigned in
     * insertion order, which is reading order, for old and new books alike.
     */
    @Query(
        "SELECT c.* FROM ChunkEntity c LEFT JOIN EmbeddingEntity e " +
            "ON e.chunkId = c.id AND e.model = :model " +
            "WHERE c.bookId = :bookId AND c.id > :afterId AND e.chunkId IS NULL " +
            "ORDER BY c.id ASC LIMIT :limit"
    )
    suspend fun getUnembeddedChunks(
        bookId: Int,
        model: String,
        limit: Int,
        afterId: Long = -1
    ): List<ChunkEntity>

    @Query("DELETE FROM EmbeddingEntity WHERE bookId = :bookId")
    suspend fun deleteEmbeddings(bookId: Int)

    @Query("DELETE FROM EmbeddingEntity WHERE bookId = :bookId AND model != :model")
    suspend fun deleteStaleEmbeddings(bookId: Int, model: String)
}
