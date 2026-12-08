/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/wuxiaworld.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Connection
import org.jsoup.Jsoup

/**
 * WuxiaWorld's catalogue endpoints are plain JSON, but novel details, chapter
 * lists and chapter bodies travel over gRPC-web. Without a protobuf runtime we
 * encode and decode just the handful of messages the plugin needs by hand,
 * matching the schema declared in the upstream plugin's embedded .proto.
 */
class WuxiaWorldSource(
    baseUrl: String = "https://www.wuxiaworld.com/",
    /** gRPC-web service root; injectable so tests can point it at a fake server. */
    private val apiRoot: String = "https://api2.wuxiaworld.com/"
) : HtmlSource(
    SiteConfig(id = "wuxiaworld", name = "Wuxia World", baseUrl = baseUrl)
) {
    private val api get() = "${apiRoot.trimEnd('/')}/wuxiaworld.api.v2."

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseEntries(fetchString("${config.site}/api/novels"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        if (query.isBlank()) return emptyList()
        return parseEntries(fetchString("${config.site}/api/novels/search?query=${encode(query)}"))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val slug = book.remoteId.trim('/')
        val novel = decodeNovel(
            grpcCall("$api${SERVICE_NOVELS}/GetNovel") { stringField(FIELD_SLUG_SELECTOR, slug) }
        ) ?: return emptyList()

        val freeChapter = novel.freeChapter.takeIf { it > 0 } ?: DEFAULT_FREE_CHAPTERS
        val listing = Proto(
            grpcCall("$api${SERVICE_CHAPTERS}/GetChapterList") { varintField(1, novel.id.toLong()) }
        )

        val chapters = mutableListOf<Triple<Int, String, String>>() // order, title, url
        for (group in listing.messages(FIELD_GROUP_LIST)) {
            for (item in group.messages(FIELD_CHAPTER_LIST)) {
                val row = decodeChapterRow(item)
                val locked = !row.unlocked ||
                    (!row.hasUnlockInfo && row.number > 0 && row.number > freeChapter)
                val suffix = if (locked) " 🔒" else ""
                chapters += Triple(
                    row.offset,
                    "${row.name}$suffix",
                    absolute("$slug/${row.slug}")
                )
            }
        }
        return chapters.sortedBy { it.first }.mapIndexed { index, (_, title, url) ->
            OnlineChapter(index = index, title = title, url = url)
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val parts = url.substringAfter("/novel/").split('/')
        if (parts.size < 2) return ""

        val response = grpcCall("$api${SERVICE_CHAPTERS}/GetChapter") {
            message(FIELD_CHAPTER_PROPERTY) {
                message(FIELD_BY_SLUGS) {
                    stringField(1, parts[0])
                    stringField(2, parts[1])
                }
            }
        }
        val content = Proto(response)
            .messages(FIELD_ITEM)
            .firstOrNull()
            ?.strings(FIELD_CONTENT_VALUE)
            ?.firstOrNull()
            ?: return ""
        return Jsoup.parseBodyFragment(content).body().readableText()
    }

    // --- decoding ---------------------------------------------------------------

    private class NovelRow {
        var id = 0
        var name = ""
        var freeChapter = -1.0
    }

    private class ChapterRow {
        var name = ""
        var slug = ""
        var number = -1.0
        var offset = 0
        var unlocked = true
        var hasUnlockInfo = false
    }

    private fun decodeNovel(payload: ByteArray): NovelRow? {
        val item = Proto(payload).messages(FIELD_ITEM).firstOrNull() ?: return null
        val row = NovelRow()
        row.id = item.varints(FIELD_NOVEL_ID).firstOrNull()?.toInt() ?: return null
        row.name = item.strings(FIELD_NOVEL_NAME).firstOrNull().orEmpty()
        val karma = item.messages(FIELD_KARMA_INFO).firstOrNull()
        val maxFree = karma?.messages(FIELD_MAX_FREE)?.firstOrNull()
        if (maxFree != null) {
            val units = maxFree.varints(1).firstOrNull() ?: 0L
            val nanos = maxFree.fixed32s(2).firstOrNull() ?: 0
            row.freeChapter = units + nanos / 1e9
        }
        return row
    }

    private fun decodeChapterRow(item: Proto): ChapterRow {
        val row = ChapterRow()
        row.name = item.strings(FIELD_CHAPTER_NAME).firstOrNull().orEmpty()
        row.slug = item.strings(FIELD_CHAPTER_SLUG).firstOrNull().orEmpty()
        item.messages(FIELD_CHAPTER_NUMBER).firstOrNull()?.let { decimal ->
            val units = decimal.varints(1).firstOrNull() ?: 0L
            val nanos = decimal.fixed32s(2).firstOrNull() ?: 0
            row.number = units + nanos / 1e9
        }
        item.varints(FIELD_CHAPTER_OFFSET).firstOrNull()?.let { row.offset = it.toInt() }
        item.messages(FIELD_UNLOCK_INFO).firstOrNull()?.let { info ->
            info.varints(1).firstOrNull()?.let { bits ->
                row.unlocked = bits != 0L
                row.hasUnlockInfo = true
            }
        }
        return row
    }

    private fun parseEntries(payload: String): List<OnlineBook> = runCatching {
        val items = JSONObject(payload).optJSONArray("items") ?: JSONArray()
        (0 until items.length()).mapNotNull { i ->
            val entry = items.getJSONObject(i)
            book(
                title = entry.optString("name"),
                url = "/novel/${entry.optString("slug")}/",
                coverUrl = entry.optString("coverUrl").takeIf { it.isNotBlank() }
            )
        }
    }.getOrDefault(emptyList())

    // --- gRPC-web transport -----------------------------------------------------

    /**
     * Posts one protobuf request inside a gRPC-web frame and returns the first
     * data frame of the reply. Bodies ride through Jsoup as an ISO-8859-1
     * string so arbitrary bytes survive unchanged.
     */
    private fun grpcCall(url: String, build: PbWriter.() -> Unit): ByteArray {
        val message = PbWriter().apply(build).toByteArray()
        val frame = ByteBuffer.allocate(5 + message.size)
        frame.put(0)
        frame.putInt(message.size)
        frame.put(message)

        val response = Jsoup.connect(url)
            // jsoup defaults to GET and refuses a request body on it.
            .method(Connection.Method.POST)
            .userAgent(BROWSER_UA)
            .header("Content-Type", "application/grpc-web+proto")
            .header("X-Grpc-Web", "1")
            .requestBody(String(frame.array(), Charsets.ISO_8859_1))
            .postDataCharset("ISO-8859-1")
            .ignoreContentType(true)
            .maxBodySize(0)
            .execute()

        val bytes = response.bodyAsBytes()
        var offset = 0
        while (offset + FRAME_HEADER <= bytes.size) {
            val compressed = bytes[offset].toInt() and 0xFF
            val length = ((bytes[offset + 1].toInt() and 0xFF) shl 24) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 3].toInt() and 0xFF) shl 8) or
                (bytes[offset + 4].toInt() and 0xFF)
            if (compressed and TRAILER_FLAG == 0) {
                val from = offset + FRAME_HEADER
                return bytes.copyOfRange(from, (from + length).coerceAtMost(bytes.size))
            }
            offset += FRAME_HEADER + length
        }
        throw IOException("No data frame in gRPC reply from [$url].")
    }

    // --- minimal protobuf wire format -------------------------------------------

    private class PbWriter {
        private val out = ByteArrayOutputStream()

        fun varintField(field: Int, value: Long) {
            tag(field, WIRE_VARINT)
            writeRawVarint(value)
        }

        fun stringField(field: Int, value: String) =
            bytesField(field, value.toByteArray(Charsets.UTF_8))

        fun bytesField(field: Int, value: ByteArray) {
            tag(field, WIRE_LEN)
            writeRawVarint(value.size.toLong())
            out.write(value)
        }

        fun message(field: Int, build: PbWriter.() -> Unit) =
            bytesField(field, PbWriter().apply(build).toByteArray())

        fun toByteArray(): ByteArray = out.toByteArray()

        private fun tag(field: Int, wire: Int) = writeRawVarint(((field shl 3) or wire).toLong())

        private fun writeRawVarint(value: Long) {
            var rest = value
            while (rest and -0x80L != 0L) {
                out.write((rest and 0x7F).toInt() or 0x80)
                rest = rest ushr 7
            }
            out.write(rest.toInt())
        }
    }

    /** Parsed protobuf message addressed per field number. */
    private class Proto(buffer: ByteArray) {
        sealed class Value {
            data class Var(val value: Long) : Value()
            data class Fixed32(val value: Int) : Value()
            data class Lengthy(val bytes: ByteArray) : Value()
        }

        private val fields = HashMap<Int, MutableList<Value>>()

        init {
            var position = 0
            fun readVarint(): Long {
                var shift = 0
                var result = 0L
                while (shift < 64) {
                    if (position >= buffer.size) break
                    val byte = buffer[position++].toInt()
                    result = result or ((byte and 0x7F).toLong() shl shift)
                    if (byte and 0x80 == 0) break
                    shift += 7
                }
                return result
            }
            while (position < buffer.size) {
                val key = readVarint()
                val field = (key ushr 3).toInt()
                when ((key and 0x7).toInt()) {
                    WIRE_VARINT -> append(field, Value.Var(readVarint()))
                    WIRE_FIXED64 -> position += 8
                    WIRE_LEN -> {
                        val length = readVarint().toInt()
                        val end = (position + length).coerceAtMost(buffer.size)
                        append(field, Value.Lengthy(buffer.copyOfRange(position, end)))
                        position = end
                    }
                    WIRE_FIXED32 -> {
                        var value = 0
                        repeat(4) {
                            value = value or ((buffer[position++].toInt() and 0xFF) shl (it * 8))
                        }
                        append(field, Value.Fixed32(value))
                    }
                    else -> break // unknown wire type; stop rather than misparse
                }
            }
        }

        private fun append(field: Int, value: Value) {
            fields.getOrPut(field) { mutableListOf() }.add(value)
        }

        fun varints(field: Int): List<Long> =
            fields[field]?.filterIsInstance<Value.Var>()?.map { it.value } ?: emptyList()

        fun fixed32s(field: Int): List<Int> =
            fields[field]?.filterIsInstance<Value.Fixed32>()?.map { it.value } ?: emptyList()

        fun strings(field: Int): List<String> =
            fields[field]?.filterIsInstance<Value.Lengthy>()
                ?.map { String(it.bytes, Charsets.UTF_8) } ?: emptyList()

        fun messages(field: Int): List<Proto> =
            fields[field]?.filterIsInstance<Value.Lengthy>()?.map { Proto(it.bytes) } ?: emptyList()
    }

    private companion object {
        const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
        const val SERVICE_NOVELS = "Novels"
        const val SERVICE_CHAPTERS = "Chapters"
        const val DEFAULT_FREE_CHAPTERS = 50.0
        const val FRAME_HEADER = 5
        const val TRAILER_FLAG = 0x80

        const val WIRE_VARINT = 0
        const val WIRE_FIXED64 = 1
        const val WIRE_LEN = 2
        const val WIRE_FIXED32 = 5

        const val FIELD_ITEM = 1
        const val FIELD_SLUG_SELECTOR = 2
        const val FIELD_NOVEL_ID = 1
        const val FIELD_NOVEL_NAME = 2
        const val FIELD_KARMA_INFO = 14
        const val FIELD_MAX_FREE = 3
        const val FIELD_GROUP_LIST = 1
        const val FIELD_CHAPTER_LIST = 6
        const val FIELD_CHAPTER_NAME = 2
        const val FIELD_CHAPTER_SLUG = 3
        const val FIELD_CHAPTER_NUMBER = 4
        const val FIELD_CONTENT_VALUE = 5
        const val FIELD_CHAPTER_OFFSET = 17
        const val FIELD_UNLOCK_INFO = 16
        const val FIELD_CHAPTER_PROPERTY = 1
        const val FIELD_BY_SLUGS = 2
    }
}
