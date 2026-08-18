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
import com.skald.data.local.dto.AnalysisStageEntity
import com.skald.data.local.dto.BookAnalysisEntity
import com.skald.data.local.dto.ChapterEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AnalysisDao {

    /* ---- book-level state ---- */

    @Upsert
    suspend fun upsertAnalysis(analysis: BookAnalysisEntity)

    @Query("SELECT * FROM BookAnalysisEntity WHERE bookId = :bookId")
    suspend fun getAnalysis(bookId: Int): BookAnalysisEntity?

    @Query("SELECT * FROM BookAnalysisEntity WHERE bookId = :bookId")
    fun observeAnalysis(bookId: Int): Flow<BookAnalysisEntity?>

    @Query("SELECT * FROM BookAnalysisEntity")
    fun observeAllAnalyses(): Flow<List<BookAnalysisEntity>>

    /**
     * Books whose pipeline has not reached COMPLETE. This is the resume list the
     * service walks on start: anything left RUNNING by a process death is picked
     * up here without the caller having to remember what was in flight.
     */
    @Query(
        "SELECT * FROM BookAnalysisEntity " +
            "WHERE stage != 'COMPLETE' AND status != 'FAILED' AND status != 'CANCELLED' " +
            "ORDER BY updatedAt ASC"
    )
    suspend fun getUnfinishedAnalyses(): List<BookAnalysisEntity>

    @Query("DELETE FROM BookAnalysisEntity WHERE bookId = :bookId")
    suspend fun deleteAnalysis(bookId: Int)

    /** Mark a book cancelled without touching its stages, for queued-then-stopped books. */
    @Query("UPDATE BookAnalysisEntity SET status = 'CANCELLED', updatedAt = :now WHERE bookId = :bookId")
    suspend fun markCancelled(bookId: Int, now: Long)

    /* ---- per-stage state ---- */

    @Upsert
    suspend fun upsertStage(stage: AnalysisStageEntity)

    @Query("SELECT * FROM AnalysisStageEntity WHERE bookId = :bookId")
    suspend fun getStages(bookId: Int): List<AnalysisStageEntity>

    @Query("SELECT * FROM AnalysisStageEntity WHERE bookId = :bookId AND stage = :stage")
    suspend fun getStage(bookId: Int, stage: String): AnalysisStageEntity?

    @Query("DELETE FROM AnalysisStageEntity WHERE bookId = :bookId")
    suspend fun deleteStages(bookId: Int)

    /* ---- chapters ---- */

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChapters(chapters: List<ChapterEntity>)

    @Query("SELECT * FROM ChapterEntity WHERE bookId = :bookId ORDER BY `index` ASC")
    suspend fun getChapters(bookId: Int): List<ChapterEntity>

    @Query("SELECT * FROM ChapterEntity WHERE bookId = :bookId ORDER BY `index` ASC")
    fun observeChapters(bookId: Int): Flow<List<ChapterEntity>>

    @Query("SELECT COUNT(*) FROM ChapterEntity WHERE bookId = :bookId")
    suspend fun countChapters(bookId: Int): Int

    @Query("SELECT * FROM ChapterEntity WHERE bookId = :bookId AND `index` = :index")
    suspend fun getChapter(bookId: Int, index: Int): ChapterEntity?

    @Query("UPDATE ChapterEntity SET analysisStatus = :status WHERE id = :chapterId")
    suspend fun setChapterStatus(chapterId: Long, status: String)

    @Query("DELETE FROM ChapterEntity WHERE bookId = :bookId")
    suspend fun deleteChapters(bookId: Int)
}
