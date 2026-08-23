/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/inkitt.ts' (MIT).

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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Inkitt's own JSON endpoints: trending list, title search and story detail. */
class InkittSource : HtmlSource(
    SiteConfig(id = "inkitt", name = "Inkitt", baseUrl = "https://www.inkitt.com")
) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseStories(fetchJson("/trending_stories?page=1&period=alltime").arr("stories"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return parseStories(fetchJson("/api/2/search/title?q=${encode(term)}&page=1").arr("stories"))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val storyId = book.remoteId.substringAfterLast('/')
        if (storyId.isEmpty()) return emptyList()
        val data = fetchJson("/api/stories/$storyId")
        val path = book.remoteId.trim('/')
        return data.arr("chapters").mapIndexedNotNull { index, element ->
            val chapter = element as? JsonObject ?: return@mapIndexedNotNull null
            val number = chapter.str("chapter_number")
            if (number.isEmpty()) return@mapIndexedNotNull null
            OnlineChapter(
                index = index,
                title = chapter.str("name").ifBlank { "Chapter $number" },
                url = absolute("$path/chapters/$number")
            )
        }
    }

    override suspend fun fetchChapterText(url: String): String =
        document(url).selectFirst("div#chapterText").readableText()

    /** `category_one` (or first genre) + id is the canonical story path. */
    private fun parseStories(stories: List<JsonElement>): List<OnlineBook> =
        stories.mapNotNull { element ->
            val story = element as? JsonObject ?: return@mapNotNull null
            val id = story.str("id")
            if (id.isEmpty()) return@mapNotNull null
            val category = story.str("category_one").takeIf { it.isNotEmpty() }
                ?: story.arr("genres").firstNotNullOfOrNull { entry ->
                    (entry as? JsonPrimitive)?.content?.takeIf { it.isNotEmpty() }
                }
            val path = "${category ?: ""}/$id"
            val vertical = story.obj("vertical_cover")
            val cover = vertical?.str("url")?.takeIf { it.isNotEmpty() }
                ?: vertical?.str("iphone")?.takeIf { it.isNotEmpty() }
                ?: story.obj("cover")?.str("url")?.takeIf { it.isNotEmpty() }
            book(
                title = story.str("title"),
                url = path,
                coverUrl = cover
            )
        }

    private fun fetchJson(path: String): JsonObject {
        val url = config.site + path
        return runCatching {
            json.parseToJsonElement(fetchString(url)).jsonObject
        }.getOrElse { throw IOException("Inkitt returned invalid JSON.", it) }
    }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()
}
