/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

import android.app.Application
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.skald.domain.analysis.Vectors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 23 -> 24 changes no schema; it heals data. Run against the v23 shapes of the
 * three tables it touches (copied from schemas/.../23.json).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EmbeddingHealMigrationTest {

    private lateinit var helper: SupportSQLiteOpenHelper
    private lateinit var db: SupportSQLiteDatabase

    @Before
    fun setUp() {
        val config = SupportSQLiteOpenHelper.Configuration.builder(
            ApplicationProvider.getApplicationContext<Application>()
        ).name(null).callback(object : SupportSQLiteOpenHelper.Callback(23) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE ChunkEntity (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "bookId INTEGER NOT NULL, chapterId INTEGER NOT NULL, chapterIndex INTEGER NOT NULL, " +
                        "`index` INTEGER NOT NULL, startOffset INTEGER NOT NULL, endOffset INTEGER NOT NULL, " +
                        "readerIndex INTEGER NOT NULL, text TEXT NOT NULL, wordCount INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE EmbeddingEntity (chunkId INTEGER PRIMARY KEY NOT NULL, " +
                        "bookId INTEGER NOT NULL, model TEXT NOT NULL, dimension INTEGER NOT NULL, " +
                        "vector BLOB NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE AnalysisStageEntity (bookId INTEGER NOT NULL, stage TEXT NOT NULL, " +
                        "status TEXT NOT NULL, completedItems INTEGER NOT NULL, totalItems INTEGER NOT NULL, " +
                        "error TEXT, updatedAt INTEGER NOT NULL, PRIMARY KEY(bookId, stage))"
                )
                db.execSQL(
                    "CREATE TABLE BookAnalysisEntity (bookId INTEGER PRIMARY KEY NOT NULL, " +
                        "stage TEXT NOT NULL, status TEXT NOT NULL, currentItem TEXT, " +
                        "completedItems INTEGER NOT NULL, totalItems INTEGER NOT NULL, error TEXT, " +
                        "attempt INTEGER NOT NULL, totalCharacters INTEGER NOT NULL, " +
                        "totalWords INTEGER NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }).build()
        helper = FrameworkSQLiteOpenHelperFactory().create(config)
        db = helper.writableDatabase
    }

    @After
    fun tearDown() = helper.close()

    private fun chunk(id: Long, bookId: Int) = db.execSQL(
        "INSERT INTO ChunkEntity VALUES (?, ?, 1, 0, 0, 0, 0, 0, 't', 1)",
        arrayOf<Any>(id, bookId)
    )

    private fun vector(chunkId: Long, bookId: Int, v: FloatArray) = db.execSQL(
        "INSERT INTO EmbeddingEntity VALUES (?, ?, 'm', ?, ?)",
        arrayOf<Any>(chunkId, bookId, v.size, Vectors.toBytes(v))
    )

    private fun finishedBook(bookId: Int) {
        db.execSQL("INSERT INTO AnalysisStageEntity VALUES (?, 'EMBEDDING', 'DONE', 2, 2, NULL, 0)", arrayOf<Any>(bookId))
        db.execSQL("INSERT INTO AnalysisStageEntity VALUES (?, 'CHUNKING', 'DONE', 2, 2, NULL, 0)", arrayOf<Any>(bookId))
        db.execSQL(
            "INSERT INTO BookAnalysisEntity VALUES (?, 'COMPLETE', 'DONE', NULL, 0, 0, NULL, 1, 0, 0, 0, 0)",
            arrayOf<Any>(bookId)
        )
    }

    private fun string(sql: String, vararg args: Any): String =
        db.query(sql, args).use { it.moveToFirst(); it.getString(0) }

    private fun count(sql: String): Int = db.query(sql).use { it.moveToFirst(); it.getInt(0) }

    @Test
    fun `zero vectors are dropped and only short books are sent back to embedding`() {
        // Book 1: fully embedded with real vectors. Must be left alone.
        chunk(1, 1); chunk(2, 1)
        vector(1, 1, floatArrayOf(0.6f, 0.8f)); vector(2, 1, floatArrayOf(1f, 0f))
        finishedBook(1)
        // Book 2: one zero vector (failed embed) and one chunk the pager skipped.
        chunk(3, 2); chunk(4, 2); chunk(5, 2)
        vector(3, 2, floatArrayOf(0.6f, 0.8f)); vector(4, 2, FloatArray(2))
        finishedBook(2)

        DatabaseHelper.MANUAL_MIGRATION_23_24.migrate(db)

        assertEquals(3, count("SELECT COUNT(*) FROM EmbeddingEntity"))
        assertEquals(0, count("SELECT COUNT(*) FROM EmbeddingEntity WHERE chunkId = 4"))

        val stage = "SELECT status FROM AnalysisStageEntity WHERE bookId = ? AND stage = ?"
        assertEquals("DONE", string(stage, 1, "EMBEDDING"))
        assertEquals("PENDING", string(stage, 2, "EMBEDDING"))
        assertEquals("DONE", string(stage, 2, "CHUNKING"))

        val book = "SELECT stage || '/' || status FROM BookAnalysisEntity WHERE bookId = ?"
        assertEquals("COMPLETE/DONE", string(book, 1))
        assertEquals("EMBEDDING/PENDING", string(book, 2))
    }
}
