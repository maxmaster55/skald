/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/konkon.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup

/**
 * Site/API split: the reader lives at konkon.ink while every data call goes
 * to api-k.konkon.ink, including cover images whose media keys are passed as
 * base64 path segments.
 */
class KonkonSource : HtmlSource(
    SiteConfig(id = "konkon", name = "Konkon", baseUrl = "https://konkon.ink")
) {

    private val json = Json { ignoreUnknownKeys = true }

    private val api = "https://api-k.konkon.ink"

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseNovelSummaries(getJson("/api/public/novels_trending?limit=$PAGE_SIZE").arr("data"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return parseNovelSummaries(getJson("/api/public/search?q=${encode(term)}").arr("results"))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val slug = book.remoteId.substringAfter("/read/", book.remoteId.trim('/')).trim('/')
        if (slug.isEmpty()) return emptyList()

        // Chapters are paginated alongside the novel metadata; walk the pages.
        val first = getJson("/api/public/novels/${encode(slug)}?page=1&per_page=$PAGE_SIZE").obj("data")
            ?: return emptyList()
        val pages = mutableListOf(first)
        val lastPage = first.obj("chapters_pagination")?.str("last_page")?.toIntOrNull() ?: 1
        for (page in 2..lastPage.coerceAtMost(MAX_CHAPTER_PAGES)) {
            val next = getJson("/api/public/novels/${encode(slug)}?page=$page&per_page=$PAGE_SIZE").obj("data")
                ?: break
            pages.add(next)
        }

        return pages.flatMap { page ->
            page.arr("volumes").mapNotNull { it as? JsonObject }
        }
            .sortedBy { it.str("order").toDoubleOrNull() ?: 0.0 }
            .flatMap { volume ->
                volume.arr("chapters").mapNotNull { it as? JsonObject }
                    .sortedBy { it.str("sort_order").toDoubleOrNull() ?: 0.0 }
            }
            .filter { it.str("status") == "published" }
            .mapIndexedNotNull { index, chapter ->
                val id = chapter.str("id")
                val chapterSlug = chapter.str("slug")
                if (id.isEmpty() || chapterSlug.isEmpty()) return@mapIndexedNotNull null
                val locked = chapter.str("is_locked") == "true" && chapter.str("user_has_access") != "true"
                OnlineChapter(
                    index = index,
                    title = (if (locked) "🔒 " else "") + chapter.str("title").ifBlank { "Chapter ${index + 1}" },
                    url = absolute("/read/chapter/$id/$chapterSlug")
                )
            }
    }

    override suspend fun fetchChapterText(url: String): String {
        val id = CHAPTER_ID_PATTERN.find(url)?.groupValues?.get(1) ?: return ""
        val chapter = getJson("/api/public/chapters/$id").obj("data") ?: return ""
        if (chapter.str("locked") == "true" || chapter.str("is_locked") == "true") {
            if (chapter.str("user_has_access") != "true") throw IOException("This chapter is locked.")
        }
        val content = chapter.str("content")
        if (content.isBlank()) return ""
        return Jsoup.parse(content).body().readableText()
    }

    /** Media keys travel base64-encoded inside the media API path. */
    private fun coverUrl(novel: JsonObject): String? {
        val key = novel.str("featured_image_thumb_medium_key")
            .ifEmpty { novel.str("featured_image_key") }
            .ifEmpty { novel.str("featured_image_thumb_small_key") }
            .ifEmpty { novel.str("featured_image") }
        if (key.isEmpty()) return null
        return "$api/api/media/k/${Base64.getEncoder().encodeToString(key.toByteArray(Charsets.UTF_8))}"
    }

    private fun parseNovelSummaries(novels: List<JsonElement>): List<OnlineBook> =
        novels.mapNotNull { element ->
            val novel = element as? JsonObject ?: return@mapNotNull null
            book(
                title = novel.str("title"),
                url = "/read/${novel.str("slug")}",
                coverUrl = coverUrl(novel)
            )
        }

    private fun getJson(path: String): JsonObject =
        runCatching { json.parseToJsonElement(fetchString(api + path)).jsonObject }
            .getOrElse { throw IOException("Konkon returned invalid JSON.", it) }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()

    private companion object {
        const val PAGE_SIZE = 20
        const val MAX_CHAPTER_PAGES = 20
        val CHAPTER_ID_PATTERN = Regex("""/read/chapter/(\d+)""")
    }
}
