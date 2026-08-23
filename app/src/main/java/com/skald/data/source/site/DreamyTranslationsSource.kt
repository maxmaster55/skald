/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/dreamyTranslations.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.nio.charset.StandardCharsets
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup

/**
 * Next.js App Router site speaking React Server Component flight records.
 * The plain HTML response embeds the whole flight stream as escaped chunks of
 * `self.__next_f.push([1,"…"])`, which are reassembled here and mined for the
 * project list, novel details and chapter bodies.
 */
class DreamyTranslationsSource : HtmlSource(
    SiteConfig(id = "dreamyTranslations", name = "Dreamy Translations", baseUrl = "https://dreamy-translations.com")
) {

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var seriesCache: List<OnlineBook>? = null

    override suspend fun fetchPopular(): List<OnlineBook> =
        allNovels()

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim().lowercase()
        if (term.isEmpty()) return emptyList()
        return allNovels().filter { it.title.lowercase().contains(term) }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val path = book.remoteId.trimStart('/')
        val data = extractObject(flight(fetchString(absolute(path))), "\"chapters\":[") ?: return emptyList()
        val chapters = data.arr("chapters")
        return chapters.mapIndexedNotNull { position, element ->
            val chapter = element as? JsonObject ?: return@mapIndexedNotNull null
            val index = chapter.str("index").toIntOrNull() ?: return@mapIndexedNotNull null
            val title = chapter.str("title").ifBlank { "Chapter ${index + 1}" }
            OnlineChapter(
                index = position,
                title = if (chapter.str("free") == "true") title else "🔒 $title",
                url = absolute("$path/chapter/$index")
            )
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val stream = flight(fetchString(url))
        val data = extractChapter(stream) ?: return ""
        if (data.str("hasAccess") != "true") return ""

        var content = data.obj("chapter")?.str("content").orEmpty()

        // Content may be a `$ref` into a streamed text record.
        REFERENCE_PATTERN.matchEntire(content)?.let { match ->
            findDeferredText(stream, match.groupValues[1])?.let { content = it }
        }
        if (content.isBlank()) return ""

        return Jsoup.parse(content).body().readableText()
    }

    private fun allNovels(): List<OnlineBook> {
        seriesCache?.let { return it }
        synchronized(this) {
            seriesCache?.let { return it }
            val data = extractObject(flight(fetchString(absolute("/series"))), "\"projects\"")
            val novels = data?.arr("projects").orEmpty().mapNotNull { element ->
                val project = element as? JsonObject ?: return@mapNotNull null
                val slug = project.str("slug")
                val id = project.str("id")
                if (slug.isEmpty()) return@mapNotNull null
                book(
                    title = project.str("title"),
                    url = "/novel/$slug",
                    coverUrl = data?.str(id)?.ifEmpty { null }
                )
            }
            seriesCache = novels
            return novels
        }
    }

    /** Rebuilds the flight stream from the page's inline push chunks. */
    private fun flight(html: String): String = buildString {
        for (match in FLIGHT_CHUNK.findAll(html)) {
            append(
                runCatching {
                    json.parseToJsonElement("\"${match.groupValues[1]}\"").jsonPrimitive.content
                }.getOrDefault("")
            )
            append('\n')
        }
    }

    /** Finds the JSON record line carrying [marker] and unwraps its payload. */
    private fun extractObject(stream: String, marker: String): JsonObject? {
        val line = stream.lineSequence().firstOrNull { it.contains(marker) } ?: return null
        val colon = line.indexOf(':')
        if (colon == -1) return null
        return runCatching {
            when (val parsed = json.parseToJsonElement(line.substring(colon + 1))) {
                // Flight records commonly hold the application data at index 3.
                is JsonArray -> parsed.getOrNull(3) as? JsonObject
                is JsonObject -> parsed
                else -> null
            }
        }.getOrNull()
    }

    private fun extractChapter(stream: String): JsonObject? {
        for (line in stream.lineSequence()) {
            if (!line.contains("\"chapter\"") || !line.contains("\"hasAccess\"")) continue
            val colon = line.indexOf(':')
            if (colon == -1) continue
            val payload = runCatching { json.parseToJsonElement(line.substring(colon + 1)) }.getOrNull() ?: continue
            when (payload) {
                is JsonArray -> (payload.getOrNull(3) as? JsonObject)?.takeIf { it.containsKey("chapter") }?.let { return it }
                is JsonObject -> if (payload.containsKey("chapter")) return payload
                else -> {}
            }
        }

        // The record wasn't directly parseable; locate `"chapter":{` and walk
        // back to its enclosing object, balancing braces inside strings.
        val markerIndex = stream.indexOf("\"chapter\":{")
        if (markerIndex >= 0) {
            var open = markerIndex
            while (true) {
                open = stream.lastIndexOf('{', open)
                if (open < 0) break
                val candidate = balanceParse(stream, open)
                if (candidate != null && candidate.containsKey("chapter")) return candidate
                open -= 1
                if (open < 0) break
            }
        }

        for (line in stream.lineSequence()) {
            val colon = line.indexOf(':')
            if (colon == -1) continue
            val raw = line.substring(colon + 1)
            if (!raw.startsWith("[") && !raw.startsWith("{")) continue
            val payload = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: continue
            when (payload) {
                is JsonArray -> for (element in payload) {
                    (element as? JsonObject)?.takeIf { it.containsKey("chapter") }?.let { return it }
                }
                is JsonObject -> if (payload.containsKey("chapter")) return payload
                else -> {}
            }
        }
        return null
    }

    private fun balanceParse(stream: String, start: Int): JsonObject? {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until stream.length) {
            when {
                inString -> when {
                    escaped -> escaped = false
                    stream[i] == '\\' -> escaped = true
                    stream[i] == '"' -> inString = false
                }
                stream[i] == '"' -> inString = true
                stream[i] == '{' -> depth++
                stream[i] == '}' -> {
                    depth--
                    if (depth == 0) {
                        return runCatching {
                            json.parseToJsonElement(stream.substring(start, i + 1))
                        }.getOrNull() as? JsonObject
                    }
                }
            }
        }
        return null
    }

    /** Streamed text records look like `<id>:T<hex-byte-length>,<raw text>`. */
    private fun findDeferredText(stream: String, refId: String): String? {
        val match = Regex("""(?:^|\n)$refId:T([0-9a-fA-F]+),""").find(stream) ?: return null
        val byteLength = match.groupValues[1].toInt(16)
        val rest = stream.substring(match.range.last + 1).toByteArray(StandardCharsets.UTF_8)
        val sliced = if (byteLength < rest.size) rest.copyOf(byteLength) else rest
        return String(sliced, StandardCharsets.UTF_8)
    }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()

    private companion object {
        val FLIGHT_CHUNK = Regex("""self\.__next_f\.push\(\[1,\s*"((?:[^"\\]|\\.)*)"\]\)""")
        val REFERENCE_PATTERN = Regex("""\$(\w+)""")
    }
}
