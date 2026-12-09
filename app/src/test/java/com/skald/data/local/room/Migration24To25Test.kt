/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Builds a real v24 database from the exported 24.json, then opens it with the current
 * [BookDatabase]. Room runs AutoMigration(24, 25) and validates every table and index
 * against the v25 entities on open, so a wrong migration throws here.
 *
 * MigrationTestHelper is not used: it reads schemas from test assets, which AGP does not
 * provide to JVM unit tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class Migration24To25Test {

    @Test
    fun `24 to 25 adds the history index and keeps rows`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val file = context.getDatabasePath("migration-test").apply { parentFile?.mkdirs(); delete() }

        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val schema = JSONObject(File(SCHEMAS, "24.json").readText()).getJSONObject("database")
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
            db.version = 24
            db.execSQL("INSERT INTO HistoryEntity (id, bookId, time) VALUES (1, 7, 100), (2, 7, 200)")
        }

        val room = Room.databaseBuilder(context, BookDatabase::class.java, file.absolutePath)
            .allowMainThreadQueries()
            .build()
        try {
            val db = room.openHelper.writableDatabase
            // Room runs every later auto-migration too, up to the current version.
            assertEquals(26, db.version)
            db.query("SELECT COUNT(*), MAX(time) FROM HistoryEntity WHERE bookId = 7").use { c ->
                c.moveToFirst()
                assertEquals(2, c.getInt(0))
                assertEquals(200L, c.getLong(1))
            }
            val indexColumns = db.query("PRAGMA index_info('index_HistoryEntity_bookId_time')").use { c ->
                buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
            }
            assertEquals(listOf("bookId", "time"), indexColumns)
        } finally {
            room.close()
        }
    }

    private companion object {
        val SCHEMAS = File("schemas/com.skald.data.local.room.BookDatabase")
    }
}
