/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Makes sure the default category row (id -1) exists, every time the database opens.
 *
 * This used to be an eager DAO call inside the Hilt provider, which forced the DB open,
 * any pending migration and a write onto whichever thread first injected the database —
 * usually main, during cold start — and needed `allowMainThreadQueries()` app-wide.
 *
 * `onOpen`, not `onCreate`: existing installs that lost the row must get it back.
 * Raw SQL through [SupportSQLiteDatabase], never the DAO: the DAO would recurse into
 * the half-built database. `onOpen` runs after migrations, so the columns are current.
 */
object DefaultCategoryCallback : RoomDatabase.Callback() {
    const val SQL = "INSERT OR IGNORE INTO CategoryEntity " +
        "(id, title, `order`, sortOrder, sortOrderDescending) VALUES (-1, '', -1, 'LAST_READ', 1)"

    override fun onOpen(db: SupportSQLiteDatabase) {
        db.execSQL(SQL)
    }
}
