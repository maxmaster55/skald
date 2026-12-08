/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.backup

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteStatement
import com.skald.data.local.room.BookDatabase
import javax.inject.Inject
import javax.inject.Singleton

/** Raw SQL copy of the backed-up tables. Must run off the main thread. */
@Singleton
class LibraryBackupDatabase @Inject constructor(private val database: BookDatabase) {

    val schemaVersion: Int get() = database.openHelper.readableDatabase.version

    /** Reads every backed-up table inside one transaction, so the file is one consistent moment. */
    fun snapshot(): Map<String, BackupTable> {
        lateinit var tables: Map<String, BackupTable>
        database.runInTransaction {
            val db = database.openHelper.writableDatabase
            tables = BackupTables.BACKED_UP.associateWith { readTable(db, it) }
        }
        return tables
    }

    /**
     * Replaces the library with [tables] in one transaction: any failing insert
     * rolls back the deletes too, so a failed import leaves the old library.
     */
    fun replaceAll(tables: Map<String, BackupTable>) {
        database.runInTransaction {
            val db = database.openHelper.writableDatabase
            (BackupTables.CLEARED_ON_IMPORT + BackupTables.BACKED_UP).forEach { db.execSQL("DELETE FROM `$it`") }
            tables.forEach { (name, table) -> insertRows(db, name, table) }
        }
    }

    private fun readTable(db: SupportSQLiteDatabase, table: String): BackupTable =
        db.query("SELECT * FROM `$table`").use { cursor ->
            val columns = cursor.columnNames.toList()
            val rows = buildList {
                while (cursor.moveToNext()) {
                    add(columns.indices.map { cursor.cell(it, table, columns[it]) })
                }
            }
            BackupTable(columns, rows)
        }

    private fun Cursor.cell(index: Int, table: String, column: String): SqlValue = when (getType(index)) {
        Cursor.FIELD_TYPE_NULL -> SqlValue.Null
        Cursor.FIELD_TYPE_INTEGER -> SqlValue.Integer(getLong(index))
        Cursor.FIELD_TYPE_FLOAT -> SqlValue.Real(getDouble(index))
        Cursor.FIELD_TYPE_STRING -> SqlValue.Text(getString(index))
        else -> throw LibraryBackupException("$table.$column holds binary data, which the backup does not carry.")
    }

    private fun insertRows(db: SupportSQLiteDatabase, table: String, data: BackupTable) {
        if (data.rows.isEmpty()) return
        val columns = data.columns.joinToString { "`$it`" }
        val placeholders = data.columns.joinToString { "?" }
        db.compileStatement("INSERT INTO `$table` ($columns) VALUES ($placeholders)").use { statement ->
            data.rows.forEach { row ->
                statement.clearBindings()
                row.forEachIndexed { index, value -> statement.bind(index + 1, value) }
                statement.executeInsert()
            }
        }
    }

    private fun SupportSQLiteStatement.bind(index: Int, value: SqlValue) = when (value) {
        SqlValue.Null -> bindNull(index)
        is SqlValue.Integer -> bindLong(index, value.value)
        is SqlValue.Real -> bindDouble(index, value.value)
        is SqlValue.Text -> bindString(index, value.value)
    }
}
