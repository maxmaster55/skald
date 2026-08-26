/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.skald.data.local.dto.OnlineChapterEntity
import kotlinx.coroutines.flow.Flow

/** Row of [OnlineChapterDao.observeDownloadedCounts]. */
data class DownloadedCount(val bookId: Int, val downloaded: Int)

@Dao
interface OnlineChapterDao {

    @Query("SELECT * FROM OnlineChapterEntity WHERE bookKey = :bookKey ORDER BY position ASC")
    fun observe(bookKey: String): Flow<List<OnlineChapterEntity>>

    @Query("SELECT * FROM OnlineChapterEntity WHERE bookKey = :bookKey ORDER BY position ASC")
    suspend fun forBook(bookKey: String): List<OnlineChapterEntity>

    /**
     * Grouped by position on purpose: a site that changes a chapter's URL leaves
     * two rows at the same position, and counting it twice writes the chapter
     * into the book twice and doubles every later reader offset.
     */
    @Query(
        "SELECT * FROM OnlineChapterEntity " +
            "WHERE bookKey = :bookKey AND downloaded = 1 GROUP BY position ORDER BY position ASC"
    )
    suspend fun downloadedForBook(bookKey: String): List<OnlineChapterEntity>

    @Query("UPDATE OnlineChapterEntity SET downloaded = :downloaded WHERE bookKey = :bookKey AND url = :url")
    suspend fun setDownloaded(bookKey: String, url: String, downloaded: Boolean)

    @Query(
        "UPDATE OnlineChapterEntity SET downloaded = 1, lines = :lines " +
            "WHERE bookKey = :bookKey AND url = :url"
    )
    suspend fun markDownloaded(bookKey: String, url: String, lines: Int)

    /** Line the chapter at [position] starts on in the assembled book. */
    @Query(
        "SELECT COALESCE(SUM(lines), 0) FROM " +
            "(SELECT MAX(lines) AS lines FROM OnlineChapterEntity " +
            "WHERE bookKey = :bookKey AND downloaded = 1 AND position < :position " +
            "GROUP BY position)"
    )
    suspend fun readerIndexOf(bookKey: String, position: Int): Int

    /** Chapters of a shelved book, downloaded or not. */
    @Query("SELECT * FROM OnlineChapterEntity WHERE bookId = :bookId ORDER BY position ASC")
    fun observeForBookId(bookId: Int): Flow<List<OnlineChapterEntity>>

    /**
     * How many chapters each shelved book holds on disk, for the library's
     * "available offline" row. DISTINCT position for the same reason
     * [downloadedForBook] groups by it: a renamed chapter URL leaves two rows
     * at one position and would otherwise be counted twice.
     */
    @Query(
        "SELECT bookId AS bookId, COUNT(DISTINCT position) AS downloaded " +
            "FROM OnlineChapterEntity WHERE downloaded = 1 AND bookId IS NOT NULL " +
            "GROUP BY bookId"
    )
    fun observeDownloadedCounts(): Flow<List<DownloadedCount>>

    @Query("SELECT * FROM OnlineChapterEntity WHERE bookId = :bookId ORDER BY position ASC LIMIT 1")
    suspend fun anyForBookId(bookId: Int): OnlineChapterEntity?

    /** Ties a freshly imported book to the chapters already stored for it. */
    @Query("UPDATE OnlineChapterEntity SET bookId = :bookId WHERE bookKey = :bookKey")
    suspend fun linkBook(bookKey: String, bookId: Int)

    @Query("DELETE FROM OnlineChapterEntity WHERE bookKey = :bookKey")
    suspend fun deleteForBook(bookKey: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoring(chapters: List<OnlineChapterEntity>): List<Long>

    @Query("UPDATE OnlineChapterEntity SET position = :position, title = :title WHERE bookKey = :bookKey AND url = :url")
    suspend fun refresh(bookKey: String, url: String, position: Int, title: String)

    /**
     * Stores a freshly fetched chapter list without disturbing what is already
     * downloaded.
     *
     * A plain REPLACE would reset every row's [OnlineChapterEntity.downloaded]
     * back to false on each refresh — the chapter list is re-fetched every time
     * the sheet opens, so that would erase the very state this table exists to
     * keep. Insert-ignore adds what is new; the update fixes titles and
     * positions when a site renames or inserts a chapter.
     */
    @Transaction
    suspend fun upsertKeepingDownloads(chapters: List<OnlineChapterEntity>) {
        if (chapters.isEmpty()) return
        insertIgnoring(chapters)
        chapters.forEach { refresh(it.bookKey, it.url, it.position, it.title) }
    }
}
