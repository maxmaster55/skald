/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/lightnovelworld.ts' (MIT).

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

/** Django-ish catalogue: server-rendered listings plus offset-paged chapter JSON. */
class LightNovelWorldSource : HtmlSource(
    SiteConfig(id = "lightnovelworld", name = "LightNovelWorld", baseUrl = "https://lightnovelworld.org/")
) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}advanced-search/?sort=popular"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return runCatching {
            val body = fetchString("${config.site}api/search/?q=${encode(term)}&search_type=title")
            val root = json.parseToJsonElement(body).jsonObject
            root.arr("novels").mapNotNull { element ->
                val novel = element as? JsonObject ?: return@mapNotNull null
                val slug = novel.str("slug")
                val title = novel.str("title")
                if (slug.isEmpty() || title.isEmpty()) return@mapNotNull null
                book(title = title, url = "novel/$slug/", coverUrl = cover(novel.str("cover_path")))
            }
        }.getOrDefault(emptyList())
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val slug = book.remoteId.trim('/')
            .removePrefix("novel/").trim('/')
        if (slug.isEmpty()) return emptyList()

        data class Row(val number: Double, val title: String, val url: String)

        val apiBase = "${config.site}api/novel/$slug/chapters/?limit=$PAGE_LIMIT"
        val rows = mutableListOf<Row>()
        var total = -1L
        for (offset in 0 until MAX_OFFSETS * PAGE_LIMIT step PAGE_LIMIT) {
            val page = runCatching {
                json.parseToJsonElement(fetchString("$apiBase&offset=$offset")).jsonObject
            }.getOrNull() ?: break
            if (total < 0) total = page.str("total_chapters").toDoubleOrNull()?.toLong() ?: -1L
            val chapters = page.arr("chapters")
            chapters.forEach { element ->
                val chapter = element as? JsonObject ?: return@forEach
                val number = chapter.str("number").toDoubleOrNull() ?: return@forEach
                rows.add(
                    Row(
                        number,
                        chapter.str("title").trim().ifBlank { "Chapter ${number.toInt()}" },
                        absolute("novel/$slug/chapter/${number.toInt()}/")
                    )
                )
            }
            if (chapters.isEmpty()) break
            if (total in 0 until offset + PAGE_LIMIT) break
        }
        return rows.sortedBy { it.number }.mapIndexed { index, row ->
            OnlineChapter(index = index, title = row.title, url = row.url)
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        val container = page.selectFirst("#chapterText")
            ?: throw IOException("LightNovelWorld chapter container missing.")
        container.select("script, style, ins, iframe, .ads, .ad-container, .watermark").remove()
        container.select("[style]").forEach { it.removeAttr("style") }
        return container.readableText()
    }

    private fun parseListing(page: org.jsoup.nodes.Document): List<OnlineBook> {
        val seen = mutableSetOf<String>()
        return page.select(".card-cover-link").mapNotNull { item ->
            val rawPath = item.attr("href").trim()
            if (rawPath.isEmpty()) return@mapNotNull null
            val cleanPath = rawPath.trimStart('/').let { if (it.endsWith('/')) it else "$it/" }
            if (!seen.add(cleanPath)) return@mapNotNull null
            val img = item.selectFirst("img")
            book(
                title = img?.attr("alt")?.trim().orEmpty(),
                url = cleanPath,
                coverUrl = cover(img?.attr("src").orEmpty())
            )
        }
    }

    /** Cover paths are site-relative; empty stays empty. */
    private fun cover(path: String): String? {
        val cleaned = path.trimStart('/')
        return cleaned.takeIf { it.isNotEmpty() }?.let { config.site + it }
    }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.arr(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()

    private companion object {
        const val PAGE_LIMIT = 500
        const val MAX_OFFSETS = 10
    }
}
