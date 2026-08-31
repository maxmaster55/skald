/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.skald.data.local.dto.AudiobookChapterEntity
import com.skald.data.local.dto.AudiobookEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AudiobookDao {

    @Upsert
    suspend fun upsert(audiobook: AudiobookEntity): Long

    @Query("SELECT * FROM AudiobookEntity WHERE bookId = :bookId")
    suspend fun getForBook(bookId: Int): AudiobookEntity?

    @Query("SELECT * FROM AudiobookEntity WHERE id = :id")
    suspend fun getForBookById(id: Long): AudiobookEntity?

    @Query("SELECT * FROM AudiobookEntity WHERE bookId = :bookId")
    fun observeForBook(bookId: Int): Flow<AudiobookEntity?>

    /**
     * Every generated or partially generated audiobook with its book identity
     * and chapter counters. Keeping the join in Room means the top-level audio
     * shelf reacts to generation and metadata changes without N+1 queries.
     */
    @Query(
        """
        SELECT
            audiobook.id AS audiobookId,
            audiobook.bookId AS bookId,
            book.title AS title,
            book.author AS author,
            book.image AS coverUri,
            audiobook.status AS status,
            audiobook.progress AS progress,
            audiobook.durationMs AS durationMs,
            audiobook.error AS error,
            audiobook.updatedAt AS updatedAt,
            COUNT(chapter.id) AS chapterCount,
            COALESCE(SUM(CASE
                WHEN chapter.status = 'COMPLETE' OR chapter.status = 'SKIPPED' THEN 1
                ELSE 0
            END), 0) AS completedChapters
        FROM AudiobookEntity AS audiobook
        INNER JOIN BookEntity AS book ON book.id = audiobook.bookId
        LEFT JOIN AudiobookChapterEntity AS chapter ON chapter.audiobookId = audiobook.id
        GROUP BY audiobook.id
        ORDER BY
            CASE audiobook.status
                WHEN 'GENERATING' THEN 0
                WHEN 'PAUSED' THEN 1
                WHEN 'COMPLETE' THEN 2
                ELSE 3
            END,
            audiobook.updatedAt DESC
        """
    )
    fun observeLibrary(): Flow<List<AudiobookLibraryRow>>

    @Query("SELECT * FROM AudiobookEntity WHERE status = 'GENERATING' OR status = 'PAUSED'")
    suspend fun getUnfinished(): List<AudiobookEntity>

    /**
     * Rows a previous process left mid-render, for the startup resume.
     *
     * Distinct from [getUnfinished]: that one includes PAUSED, which is the user
     * having explicitly stopped a run, and an explicit stop must never be undone
     * by a background restart. Only a row still marked GENERATING is a genuine
     * orphan of a killed process.
     */
    @Query("SELECT * FROM AudiobookEntity WHERE status = 'GENERATING'")
    suspend fun getAbandoned(): List<AudiobookEntity>

    @Query("DELETE FROM AudiobookEntity WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: Int)

    /**
     * Live-adjustable: the generator polls this between chapters, so changing
     * it while a render is running takes effect on its very next chapter
     * without restarting the run.
     */
    @Query("UPDATE AudiobookEntity SET bufferChapters = :count WHERE bookId = :bookId")
    suspend fun setBufferChapters(bookId: Int, count: Int)

    @Upsert
    suspend fun upsertChapter(chapter: AudiobookChapterEntity)

    @Query("SELECT * FROM AudiobookChapterEntity WHERE audiobookId = :audiobookId ORDER BY chapterIndex ASC")
    suspend fun getChapters(audiobookId: Long): List<AudiobookChapterEntity>

    @Query("SELECT * FROM AudiobookChapterEntity WHERE audiobookId = :audiobookId ORDER BY chapterIndex ASC")
    fun observeChapters(audiobookId: Long): Flow<List<AudiobookChapterEntity>>

    /** The resume point: the next chapter that is not already rendered. */
    @Query("SELECT * FROM AudiobookChapterEntity WHERE audiobookId = :audiobookId AND status != 'COMPLETE' ORDER BY chapterIndex ASC LIMIT 1")
    suspend fun nextPendingChapter(audiobookId: Long): AudiobookChapterEntity?

    @Query("SELECT * FROM AudiobookChapterEntity WHERE audiobookId = :audiobookId AND chapterIndex = :chapterIndex")
    suspend fun getChapter(audiobookId: Long, chapterIndex: Int): AudiobookChapterEntity?

    @Query(
        "SELECT COUNT(*) FROM AudiobookChapterEntity " +
            "WHERE audiobookId = :audiobookId AND status = 'COMPLETE'"
    )
    suspend fun countComplete(audiobookId: Long): Int

    @Query("DELETE FROM AudiobookChapterEntity WHERE audiobookId = :audiobookId")
    suspend fun deleteChapters(audiobookId: Long)
}
