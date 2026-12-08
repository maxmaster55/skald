/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/chikari.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** JSON REST catalogue: `/api/novels` for listings, `/api/novels/{slug}` for detail. */
class ChikariSource(baseUrl: String = "https://chikari.moe") : HtmlSource(
    SiteConfig(id = "chikari", name = "Chikari", baseUrl = baseUrl)
) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseNovelItems(fetchJson("/api/novels?sort=popular&limit=60&offset=0").arr("items"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseNovelItems(
            fetchJson("/api/novels?sort=popular&q=${encode(query)}&limit=36&offset=0").arr("items")
        )

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val slug = book.remoteId.trim('/')
        val chapters = mutableListOf<OnlineChapter>()
        var offset = 0
        while (true) {
            val page = fetchJson("/api/novels/$slug/chapters?order=asc&limit=$CHAPTER_LIMIT&offset=$offset")
            val items = page.arr("items")
            items.forEachIndexed { position, element ->
                val chapter = element as? JsonObject ?: return@forEachIndexed
                val number = chapter.str("number")
                if (number.isEmpty()) return@forEachIndexed
                chapters.add(
                    OnlineChapter(
                        index = offset + position,
                        title = chapter.str("title").ifBlank { "Chapter $number" },
                        url = absolute("api/novels/$slug/chapters/$number/read")
                    )
                )
            }
            if (items.size < CHAPTER_LIMIT) break
            offset += CHAPTER_LIMIT
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String =
        // Chapter URLs are already absolute; stripping the site left a scheme-less path.
        fetchJson(absolute(url)).str("body")
            .split('\n')
            .mapNotNull { paragraph ->
                paragraph.trim().takeIf { it.isNotEmpty() }
            }
            .joinToString("\n\n")

    private fun parseNovelItems(items: List<JsonElement>): List<OnlineBook> =
        items.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            book(
                title = item.str("title"),
                url = item.str("slug"),
                coverUrl = item.str("cover_url").ifEmpty { null }
            )
        }

    private fun fetchJson(path: String): JsonObject {
        val url = if (path.startsWith("/")) config.site + path else path
        return runCatching {
            json.parseToJsonElement(fetchString(url)).jsonObject
        }.getOrElse { throw IOException("Chikari returned invalid JSON.", it) }
    }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.arr(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()

    private companion object {
        const val CHAPTER_LIMIT = 500
    }
}
