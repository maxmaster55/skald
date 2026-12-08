/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.backup

import android.app.Application
import android.net.Uri
import com.skald.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Export and import of the library to a file the user picks. Book files, models
 * and caches stay out: books are listed by their stored path, and a book whose
 * file is gone after an import stays in the library as missing.
 */
@Singleton
class LibraryBackup @Inject constructor(
    private val application: Application,
    private val database: LibraryBackupDatabase,
    private val preferences: LibraryBackupPreferences
) {

    suspend fun export(uri: Uri): LibraryBackupContents = withContext(Dispatchers.IO) {
        val tables = database.snapshot()
        val settings = preferences.snapshot()
        val contents = LibraryBackupContents(
            manifest = BackupManifest(
                formatVersion = BACKUP_FORMAT_VERSION,
                appVersion = BuildConfig.VERSION_NAME,
                schemaVersion = database.schemaVersion,
                createdAtEpochMs = System.currentTimeMillis(),
                tables = tables.keys.toList(),
                preferenceStores = settings.keys.toList()
            ),
            tables = tables,
            preferences = settings
        )
        val output = application.contentResolver.openOutputStream(uri, "wt")
            ?: throw LibraryBackupException("Could not open the chosen file for writing.")
        output.use { LibraryBackupCodec.write(contents, it) }
        contents
    }

    /** Reads and validates [uri] without touching the library. */
    suspend fun read(uri: Uri): LibraryBackupContents = withContext(Dispatchers.IO) {
        val input = application.contentResolver.openInputStream(uri)
            ?: throw LibraryBackupException("Could not open the chosen file.")
        input.use { LibraryBackupCodec.read(it, database.schemaVersion) }
    }

    /**
     * The database is replaced first, in one transaction; settings follow. If the
     * settings write fails the library is already replaced, and the error says so.
     */
    suspend fun restore(contents: LibraryBackupContents) = withContext(Dispatchers.IO) {
        database.replaceAll(contents.tables)
        try {
            preferences.replaceAll(contents.preferences)
        } catch (e: Exception) {
            throw LibraryBackupException("The library was restored, but the settings were not: ${e.message}", e)
        }
    }
}
