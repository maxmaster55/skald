/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/crimsonscrolls.ts' (MIT).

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
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * WordPress theme whose listings come from an admin-ajax action that answers
 * with a JSON envelope around an HTML fragment, and whose chapter lists live
 * behind a paged REST endpoint keyed by the novel's numeric id.
 */
class CrimsonScrollsSource : HtmlSource(
    SiteConfig(id = "crimsonscrolls", name = "Crimson Scrolls", baseUrl = "https://crimsonscrolls.net")
) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseNovelCards(ajax("load_novels", mapOf("page" to "1")))

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseNovelCards(ajax("live_novel_search", mapOf("query" to query)))

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        val id = page.selectFirst("#chapter-list")?.attr("data-novel")?.trim().orEmpty()
        if (id.isEmpty() || !id.all { it.isDigit() }) return emptyList()

        val chapters = mutableListOf<OnlineChapter>()
        var pageNumber = 1
        while (pageNumber <= MAX_CHAPTER_PAGES) {
            val data = runCatching {
                json.parseToJsonElement(
                    fetchString("${config.site}/wp-json/cs/v1/novels/$id/chapters?per_page=75&order=asc&page=$pageNumber")
                ).jsonObject
            }.getOrNull() ?: break
            val items = data.arr("items")
            for (element in items) {
                val chapter = element as? JsonObject ?: continue
                val href = chapter.str("url").trim()
                if (href.isEmpty()) continue
                val title = chapter.str("title").trim()
                chapters.add(
                    OnlineChapter(
                        index = chapters.size,
                        title = if (chapter.str("locked") == "true") "🔒 $title" else title,
                        url = absolute(href)
                    )
                )
            }
            val totalPages = data.str("total_pages").toIntOrNull() ?: 1
            if (items.isEmpty() || pageNumber >= totalPages) break
            pageNumber++
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        val container = page.selectFirst("#chapter-display") ?: return ""
        container.select("hr.cs-attrib-divider, div.cs-attrib, p.cs-chapter-attrib").remove()
        return container.readableText()
    }

    private fun ajax(action: String, params: Map<String, String>): Document {
        val form = (listOf("action" to action) + params.map { it.key to it.value })
            .joinToString("&") { "${encode(it.first)}=${encode(it.second)}" }
        val body = fetchString(
            "${config.site}/wp-admin/admin-ajax.php",
            referer = config.site,
            postBody = form
        )
        val html = runCatching { json.parseToJsonElement(body).jsonObject.str("html") }
            .getOrDefault("")
        if (html.isBlank()) throw IOException("Crimson Scrolls returned no listing HTML.")
        return Jsoup.parse(html)
    }

    private fun parseNovelCards(page: Document): List<OnlineBook> =
        page.select("a.live-search-item, div.novel-list-card").mapNotNull { element ->
            val title = (
                element.selectFirst("div.live-search-title")
                    ?: element.selectFirst("h3.novel-title")
                )?.text()?.trim().orEmpty()
            val href = (
                element.selectFirst("a[href]")?.attr("href") ?: element.attr("href")
                ).trim()
            if (href.isEmpty()) return@mapNotNull null
            book(
                title = title.split(' ').filter { it.isNotEmpty() }.joinToString(" "),
                url = href,
                coverUrl = (
                    element.selectFirst("img.live-search-cover")
                        ?: element.selectFirst("div.novel-cover img")
                    ).imageUrl()
            )
        }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.arr(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()

    private companion object {
        const val MAX_CHAPTER_PAGES = 20
    }
}
