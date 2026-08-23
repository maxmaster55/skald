/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/chrysanthemumgarden.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.nodes.Document

/**
 * WordPress site: browsable `/books/` listing, a full-catalogue JSON endpoint
 * filtered locally for search, covers behind a `data-breeze` lazy attribute
 * and Manhua rows skipped so only novels surface.
 */
class ChrysanthemumGardenSource : HtmlSource(
    SiteConfig(id = "chrysanthemumgarden", name = "Chrysanthemum Garden", baseUrl = "https://chrysanthemumgarden.com")
) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}/books/"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim().lowercase()
        if (term.isEmpty()) return emptyList()
        val root = runCatching {
            json.parseToJsonElement(fetchString("${config.site}/wp-json/cg/novels"))
        }.getOrNull() as? JsonArray ?: return emptyList()
        return root.mapNotNull { element ->
            val novel = element as? JsonObject ?: return@mapNotNull null
            val name = novel.str("name")
            if (!name.lowercase().contains(term)) return@mapNotNull null
            book(title = name, url = novel.str("link"))
        }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> =
        document(book.url).select("div.chapter-item > a").mapIndexedNotNull { index, anchor ->
            val href = anchor.attr("href").trim()
            if (href.isEmpty()) return@mapIndexedNotNull null
            OnlineChapter(index = index, title = anchor.text().trim(), url = absolute(href))
        }

    override suspend fun fetchChapterText(url: String): String =
        document(url).selectFirst("div#novel-content").readableText()

    private fun parseListing(page: Document): List<OnlineBook> =
        page.select("article").mapNotNull { element ->
            if (element.selectFirst("div.series-genres")?.text().orEmpty().contains("Manhua")) {
                return@mapNotNull null
            }
            val anchor = element.selectFirst("h2.novel-title > a") ?: return@mapNotNull null
            val img = element.selectFirst("div.novel-cover > img")
            val breeze = img?.attr("data-breeze")?.trim()?.takeIf { it.isNotEmpty() }
            book(
                title = anchor.text(),
                url = anchor.attr("href"),
                coverUrl = breeze?.let { absolute(it) } ?: img.imageUrl()
            )
        }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }
}
