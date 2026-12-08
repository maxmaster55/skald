/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.backup

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

const val BACKUP_FORMAT_VERSION = 1

object BackupTables {
    /** User data: what the owner made or chose, and cannot rebuild from the book files. */
    val BACKED_UP = listOf(
        "BookEntity",
        "HistoryEntity",
        "CategoryEntity",
        "ColorPresetEntity",
        "HighlightEntity",
        "ChatMessageEntity",
        "OnlineChapterEntity"
    )

    /**
     * Rebuilt by analysis or audiobook generation from the book files. They key on
     * book ids that an import replaces, so import empties them instead of leaving
     * rows that point at different books.
     */
    val CLEARED_ON_IMPORT = listOf(
        "BookAnalysisEntity",
        "AnalysisStageEntity",
        "ChapterEntity",
        "ChunkEntity",
        "EmbeddingEntity",
        "NovelEntityEntity",
        "EntityMentionEntity",
        "EntityRelationshipEntity",
        "AudiobookEntity",
        "AudiobookChapterEntity"
    )
}

/** DataStore files carried by the backup, by their on-disk name. */
val BACKED_UP_PREFERENCE_STORES = listOf("data_store", "tts", "audiobook")

class LibraryBackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** One SQLite cell. The backed-up tables hold no BLOB columns. */
sealed interface SqlValue {
    data object Null : SqlValue
    data class Integer(val value: Long) : SqlValue
    data class Real(val value: Double) : SqlValue
    data class Text(val value: String) : SqlValue
}

@Serializable
sealed interface PreferenceValue {
    @Serializable @SerialName("boolean") data class BooleanValue(val value: Boolean) : PreferenceValue
    @Serializable @SerialName("int") data class IntValue(val value: Int) : PreferenceValue
    @Serializable @SerialName("long") data class LongValue(val value: Long) : PreferenceValue
    @Serializable @SerialName("float") data class FloatValue(val value: Float) : PreferenceValue
    @Serializable @SerialName("double") data class DoubleValue(val value: Double) : PreferenceValue
    @Serializable @SerialName("string") data class StringValue(val value: String) : PreferenceValue
    @Serializable @SerialName("string_set") data class StringSetValue(val value: Set<String>) : PreferenceValue
}

@Serializable
data class BackupManifest(
    val formatVersion: Int,
    val appVersion: String,
    val schemaVersion: Int,
    val createdAtEpochMs: Long,
    val tables: List<String>,
    val preferenceStores: List<String>
)

data class BackupTable(val columns: List<String>, val rows: List<List<SqlValue>>)

data class LibraryBackupContents(
    val manifest: BackupManifest,
    val tables: Map<String, BackupTable>,
    val preferences: Map<String, Map<String, PreferenceValue>>
) {
    fun rowCount(table: String): Int = tables[table]?.rows?.size ?: 0
}

@Serializable
private data class TableJson(val columns: List<String>, val rows: List<List<JsonElement>>)

/**
 * The backup file: a zip of `manifest.json`, `tables/<table>.json` and
 * `preferences/<store>.json`. [read] validates everything before returning, so a
 * file that reaches the database is already known to be whole and compatible.
 */
object LibraryBackupCodec {
    private const val MANIFEST = "manifest.json"
    private const val TABLES_DIR = "tables/"
    private const val PREFERENCES_DIR = "preferences/"

    // Column names end up inside SQL text, so they must be plain identifiers.
    private val IDENTIFIER = Regex("[A-Za-z_][A-Za-z0-9_]*")

    private val json = Json { encodeDefaults = true }

    fun write(contents: LibraryBackupContents, output: OutputStream) {
        ZipOutputStream(output).use { zip ->
            zip.writeEntry(MANIFEST, json.encodeToString(BackupManifest.serializer(), contents.manifest))
            contents.tables.forEach { (name, table) ->
                val encoded = TableJson(table.columns, table.rows.map { row -> row.map { it.toJson() } })
                zip.writeEntry("$TABLES_DIR$name.json", json.encodeToString(TableJson.serializer(), encoded))
            }
            contents.preferences.forEach { (store, values) ->
                zip.writeEntry("$PREFERENCES_DIR$store.json", json.encodeToString(values))
            }
        }
    }

    fun read(input: InputStream, currentSchemaVersion: Int): LibraryBackupContents {
        val entries = try {
            readEntries(input)
        } catch (e: ZipException) {
            throw LibraryBackupException("The file is not a readable zip archive: ${e.message}", e)
        } catch (e: IOException) {
            throw LibraryBackupException("Could not read the file: ${e.message}", e)
        }
        val manifestText = entries[MANIFEST]
            ?: throw LibraryBackupException("Not a Skald library backup: $MANIFEST is missing.")

        try {
            val manifest = json.decodeFromString(BackupManifest.serializer(), manifestText)
            validate(manifest, currentSchemaVersion)

            val tables = manifest.tables.associateWith { name ->
                val text = entries["$TABLES_DIR$name.json"]
                    ?: throw LibraryBackupException("The backup is incomplete: table $name is missing.")
                decodeTable(name, json.decodeFromString(TableJson.serializer(), text))
            }
            val preferences = manifest.preferenceStores.associateWith { store ->
                val text = entries["$PREFERENCES_DIR$store.json"]
                    ?: throw LibraryBackupException("The backup is incomplete: settings $store are missing.")
                json.decodeFromString<Map<String, PreferenceValue>>(text)
            }
            return LibraryBackupContents(manifest, tables, preferences)
        } catch (e: SerializationException) {
            throw LibraryBackupException("The backup file is damaged: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw LibraryBackupException("The backup file is damaged: ${e.message}", e)
        }
    }

    private fun validate(manifest: BackupManifest, currentSchemaVersion: Int) {
        if (manifest.formatVersion != BACKUP_FORMAT_VERSION) {
            throw LibraryBackupException(
                "This backup uses format ${manifest.formatVersion}; this version of Skald reads format " +
                        "$BACKUP_FORMAT_VERSION. Update Skald to the version that made it (${manifest.appVersion})."
            )
        }
        if (manifest.schemaVersion > currentSchemaVersion) {
            throw LibraryBackupException(
                "This backup comes from a newer Skald (${manifest.appVersion}, database version " +
                        "${manifest.schemaVersion}); this app has database version $currentSchemaVersion. " +
                        "Update Skald before importing it."
            )
        }
        manifest.tables.firstOrNull { it !in BackupTables.BACKED_UP }?.let {
            throw LibraryBackupException("The backup contains an unknown table: $it.")
        }
        manifest.preferenceStores.firstOrNull { it !in BACKED_UP_PREFERENCE_STORES }?.let {
            throw LibraryBackupException("The backup contains unknown settings: $it.")
        }
    }

    private fun decodeTable(name: String, table: TableJson): BackupTable {
        table.columns.firstOrNull { !IDENTIFIER.matches(it) }?.let {
            throw LibraryBackupException("Table $name has an invalid column name: $it.")
        }
        val rows = table.rows.mapIndexed { index, row ->
            if (row.size != table.columns.size) {
                throw LibraryBackupException(
                    "Table $name, row ${index + 1} has ${row.size} values for ${table.columns.size} columns."
                )
            }
            row.map { it.toSqlValue(name) }
        }
        return BackupTable(table.columns, rows)
    }

    private fun readEntries(input: InputStream): Map<String, String> {
        val entries = mutableMapOf<String, String>()
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                if (entries.put(entry.name, zip.readBytes().decodeToString()) != null) {
                    throw LibraryBackupException("The backup file is damaged: ${entry.name} appears twice.")
                }
            }
        }
        return entries
    }

    private fun ZipOutputStream.writeEntry(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.encodeToByteArray())
        closeEntry()
    }

    private fun SqlValue.toJson(): JsonElement = when (this) {
        SqlValue.Null -> JsonNull
        is SqlValue.Integer -> JsonPrimitive(value)
        is SqlValue.Real -> JsonPrimitive(value)
        is SqlValue.Text -> JsonPrimitive(value)
    }

    private fun JsonElement.toSqlValue(table: String): SqlValue {
        if (this is JsonNull) return SqlValue.Null
        val primitive = this as? JsonPrimitive
            ?: throw LibraryBackupException("Table $table holds a value that is not a plain value: $this.")
        if (primitive.isString) return SqlValue.Text(primitive.content)
        primitive.longOrNull?.let { return SqlValue.Integer(it) }
        primitive.doubleOrNull?.let { return SqlValue.Real(it) }
        throw LibraryBackupException("Table $table holds a value that is not a number or text: $primitive.")
    }
}
