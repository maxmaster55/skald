package com.skald.data.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LibraryBackupCodecTest {

    private val schema = 23

    private fun contents(schemaVersion: Int = schema, formatVersion: Int = BACKUP_FORMAT_VERSION) =
        LibraryBackupContents(
            manifest = BackupManifest(
                formatVersion = formatVersion,
                appVersion = "1.0-test",
                schemaVersion = schemaVersion,
                createdAtEpochMs = 1_700_000_000_000,
                tables = listOf("BookEntity", "HighlightEntity"),
                preferenceStores = listOf("tts")
            ),
            tables = mapOf(
                "BookEntity" to BackupTable(
                    columns = listOf("id", "title", "description", "progress", "categories"),
                    rows = listOf(
                        listOf(
                            SqlValue.Integer(1), SqlValue.Text("Dune"), SqlValue.Null,
                            SqlValue.Real(0.25), SqlValue.Text("[1,2]")
                        ),
                        listOf(
                            SqlValue.Integer(2), SqlValue.Text("12"), SqlValue.Text("\"quoted\"\nline"),
                            SqlValue.Real(1.0), SqlValue.Text("[]")
                        )
                    )
                ),
                "HighlightEntity" to BackupTable(columns = listOf("id", "bookId"), rows = emptyList())
            ),
            preferences = mapOf(
                "tts" to mapOf(
                    "speed" to PreferenceValue.FloatValue(1.25f),
                    "voice" to PreferenceValue.IntValue(3),
                    "engine" to PreferenceValue.StringValue("MATCHA"),
                    "character_voices" to PreferenceValue.BooleanValue(true),
                    "since" to PreferenceValue.LongValue(5_000_000_000),
                    "ratio" to PreferenceValue.DoubleValue(0.5),
                    "tags" to PreferenceValue.StringSetValue(setOf("a", "b"))
                )
            )
        )

    private fun encode(contents: LibraryBackupContents): ByteArray =
        ByteArrayOutputStream().also { LibraryBackupCodec.write(contents, it) }.toByteArray()

    private fun decode(bytes: ByteArray) = LibraryBackupCodec.read(ByteArrayInputStream(bytes), schema)

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.encodeToByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun assertRefused(bytes: ByteArray, messagePart: String) {
        val error = assertThrows(LibraryBackupException::class.java) { decode(bytes) }
        assertTrue("'${error.message}' should mention '$messagePart'", error.message!!.contains(messagePart))
    }

    @Test
    fun `round trip keeps every row value and setting`() {
        val original = contents()
        assertEquals(original, decode(encode(original)))
    }

    @Test
    fun `older schema is accepted`() {
        val older = contents(schemaVersion = schema - 1)
        assertEquals(older, decode(encode(older)))
    }

    @Test
    fun `newer schema is refused with a clear message`() {
        assertRefused(encode(contents(schemaVersion = schema + 1)), "newer Skald")
    }

    @Test
    fun `other format version is refused`() {
        assertRefused(encode(contents(formatVersion = BACKUP_FORMAT_VERSION + 1)), "format")
    }

    @Test
    fun `a file that is not a zip is refused`() {
        assertRefused("not a backup".encodeToByteArray(), "manifest.json is missing")
    }

    @Test
    fun `a truncated file is refused`() {
        val bytes = encode(contents())
        assertThrows(LibraryBackupException::class.java) { decode(bytes.copyOf(bytes.size / 2)) }
    }

    @Test
    fun `damaged manifest json is refused`() {
        assertRefused(zipOf("manifest.json" to "{ not json"), "damaged")
    }

    @Test
    fun `a table listed in the manifest but absent is refused`() {
        val manifest = """{"formatVersion":1,"appVersion":"x","schemaVersion":23,"createdAtEpochMs":0,""" +
                """"tables":["BookEntity"],"preferenceStores":[]}"""
        assertRefused(zipOf("manifest.json" to manifest), "table BookEntity is missing")
    }

    @Test
    fun `unknown tables are refused`() {
        val manifest = """{"formatVersion":1,"appVersion":"x","schemaVersion":23,"createdAtEpochMs":0,""" +
                """"tables":["EmbeddingEntity"],"preferenceStores":[]}"""
        assertRefused(zipOf("manifest.json" to manifest), "unknown table")
    }

    @Test
    fun `column names that are not identifiers are refused`() {
        val manifest = """{"formatVersion":1,"appVersion":"x","schemaVersion":23,"createdAtEpochMs":0,""" +
                """"tables":["BookEntity"],"preferenceStores":[]}"""
        val table = """{"columns":["id`); DROP TABLE BookEntity; --"],"rows":[]}"""
        assertRefused(zipOf("manifest.json" to manifest, "tables/BookEntity.json" to table), "invalid column")
    }

    @Test
    fun `rows with the wrong number of values are refused`() {
        val manifest = """{"formatVersion":1,"appVersion":"x","schemaVersion":23,"createdAtEpochMs":0,""" +
                """"tables":["BookEntity"],"preferenceStores":[]}"""
        val table = """{"columns":["id","title"],"rows":[[1]]}"""
        assertRefused(zipOf("manifest.json" to manifest, "tables/BookEntity.json" to table), "row 1")
    }

    /** Fails when a table is added to the database without deciding whether the backup carries it. */
    @Test
    fun `every table of the latest schema is either backed up or cleared on import`() {
        val latest = File("schemas/com.skald.data.local.room.BookDatabase")
            .listFiles()!!
            .maxBy { it.nameWithoutExtension.toInt() }
        val database = Json.parseToJsonElement(latest.readText()).jsonObject["database"]!!.jsonObject
        val tables = database["entities"]!!.jsonArray.map { it.jsonObject["tableName"]!!.jsonPrimitive.content }

        assertEquals(schema, database["version"]!!.jsonPrimitive.int)
        assertEquals(tables.toSet(), (BackupTables.BACKED_UP + BackupTables.CLEARED_ON_IMPORT).toSet())
        assertEquals(
            BackupTables.BACKED_UP.size + BackupTables.CLEARED_ON_IMPORT.size,
            tables.size
        )
    }
}
