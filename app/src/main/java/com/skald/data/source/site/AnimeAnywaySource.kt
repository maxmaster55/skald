/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/animeAnyway.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Next.js site whose server-rendered pages embed their data as `__NEXT_DATA__`
 * JSON; every volume is published as its own book, so the catalogue (the
 * homepage's own volume list, cached for the session) drives both browse and
 * the locally-scored search.
 */
class AnimeAnywaySource : HtmlSource(
    SiteConfig(id = "animeanyway", name = "Anime Anyway", baseUrl = "https://animeanyway.com/")
) {

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var catalogueCache: List<Entry>? = null

    private data class Entry(val path: String, val title: String, val cover: String?)

    override suspend fun fetchPopular(): List<OnlineBook> =
        getCatalogue().mapNotNull { it.toBook() }

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return getCatalogue()
            .map { it to score(it.title, term) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .mapNotNull { it.first.toBook() }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val path = book.remoteId.trimStart('/')
        val data = fetchPageData(path) ?: return emptyList()
        val volume = data.obj("vol") ?: return emptyList()
        return volume.arr("chapters").mapIndexedNotNull { index, element ->
            val chapter = element as? JsonObject ?: return@mapIndexedNotNull null
            val keyword = chapter.str("chkeyword")
            if (keyword.isEmpty()) return@mapIndexedNotNull null
            OnlineChapter(
                index = index,
                title = chapter.str("title").ifBlank { "Chapter ${index + 1}" },
                url = absolute("$path/$keyword")
            )
        }
    }

    /** Portable Text blocks reduced to plain paragraphs. */
    override suspend fun fetchChapterText(url: String): String {
        val path = url.removePrefix(config.site).trimStart('/')
        val data = fetchPageData(path) ?: return ""
        val content = data.obj("chapter")?.arr("content") ?: return ""
        return content.mapNotNull { element ->
            val block = element as? JsonObject ?: return@mapNotNull null
            if (block.str("_type") != "block") return@mapNotNull null
            block.arr("children")
                .joinToString("") { span -> (span as? JsonObject)?.str("text").orEmpty() }
                .trim()
                .takeIf { it.isNotEmpty() }
        }.joinToString("\n\n")
    }

    private fun getCatalogue(): List<Entry> {
        catalogueCache?.let { return it }
        synchronized(this) {
            catalogueCache?.let { return it }
            val entries = fetchPageData("")?.arr("allVolumes").orEmpty().mapNotNull { element ->
                val volume = element as? JsonObject ?: return@mapNotNull null
                val path = volume.str("volkeyword")
                if (path.isEmpty()) return@mapNotNull null
                Entry(
                    path = path,
                    title = displayName(volume.str("title")),
                    cover = volume.obj("mainImage")?.obj("asset")?.str("url")?.takeIf { it.isNotEmpty() }
                )
            }
            catalogueCache = entries
            return entries
        }
    }

    /** Volume titles like "Year 3 Vol. 4" don't name the franchise; prefix those. */
    private fun displayName(title: String): String =
        if (YEAR_VOLUME_PATTERN.containsMatchIn(title)) "Classroom of the Elite: $title" else title

    private fun fetchPageData(path: String): JsonObject? {
        val html = try {
            fetchString(absolute(path))
        } catch (e: Exception) {
            return null
        }
        val match = NEXT_DATA.find(html) ?: return null
        return runCatching {
            json.parseToJsonElement(match.groupValues[1]).jsonObject
                .obj("props")?.obj("pageProps")
        }.getOrNull()
    }

    private fun Entry.toBook(): OnlineBook? =
        book(title = title, url = path, coverUrl = cover)

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun score(name: String, term: String): Int {
        val a = normalize(name)
        val b = normalize(term)
        if (a.isEmpty() || b.isEmpty()) return 0
        if (a == b) return 1000
        if (a.startsWith(b)) return 900
        if (a.contains(b)) return 800
        val tokens = b.split(' ').filter { it.isNotEmpty() }
        val matched = tokens.count { a.contains(it) }
        if (matched == tokens.size) return 700
        if (matched > 0) return matched * 500 / tokens.size
        return 0
    }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): List<JsonElement> =
        (this[key] as? JsonArray) ?: emptyList()

    private companion object {
        val YEAR_VOLUME_PATTERN = Regex("""^Year\s+\d+\s+Vol\.?\s*\d+""", RegexOption.IGNORE_CASE)
        val NEXT_DATA = Regex("""<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)</script>""")
    }
}
