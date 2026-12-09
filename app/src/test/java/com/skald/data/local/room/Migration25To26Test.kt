/*
 * Skald — AutoMigration(25, 26): stored chapter titles on audiobook rows.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Builds a real v25 database from the exported 25.json, then opens it with the current
 * [BookDatabase]: AutoMigration(25, 26) adds the nullable chapter title, and old rows
 * read back with no title (so Play knows to plan the book instead).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Migration25To26Test {

    @Test
    fun `25 to 26 adds a null chapter title and keeps rows`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val file = context.getDatabasePath("migration-test-26").apply { parentFile?.mkdirs(); delete() }

        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val schema = JSONObject(File(SCHEMAS, "25.json").readText()).getJSONObject("database")
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                entity.optJSONArray("indices")?.let { indices ->
                    for (j in 0 until indices.length()) {
                        db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                    }
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.version = 25
            db.execSQL(
                "INSERT INTO AudiobookChapterEntity " +
                    "(id, audiobookId, chapterId, chapterIndex, outputUri, durationMs, status, error, updatedAt) " +
                    "VALUES (1, 3, 0, 0, NULL, 0, 'COMPLETE', NULL, 100)"
            )
        }

        val room = Room.databaseBuilder(context, BookDatabase::class.java, file.absolutePath)
            .allowMainThreadQueries()
            .build()
        try {
            val db = room.openHelper.writableDatabase
            assertEquals(26, db.version)
            db.query("SELECT status, title FROM AudiobookChapterEntity WHERE id = 1").use { c ->
                c.moveToFirst()
                assertEquals("COMPLETE", c.getString(0))
                assertTrue(c.isNull(1))
            }
        } finally {
            room.close()
        }
    }

    private companion object {
        val SCHEMAS = File("schemas/com.skald.data.local.room.BookDatabase")
    }
}
