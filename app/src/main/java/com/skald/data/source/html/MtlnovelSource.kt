/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'multisrc/mtlnovel/template.ts' (MIT).

package com.skald.data.source.html

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.jsoup.nodes.Document

/**
 * MTLNovel and its language subdomains. The listing and chapter pages are
 * ordinary WordPress HTML, but search answers through an admin-ajax
 * autosuggest JSON endpoint, which keeps it out of [SpecSource] reach.
 */
class MtlnovelSource(config: SiteConfig) : HtmlSource(config) {

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseNovels(document("${config.site}/novel-list/?orderby=view&order=desc&status=all&pg=1"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val body = fetchString(
            "${config.site}/wp-admin/admin-ajax.php?action=autosuggest&q=${encode(query)}"
        )
        return runCatching { parseSuggestions(json.parseToJsonElement(body).jsonObject) }
            .getOrDefault(emptyList())
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val listPage = document("${book.url.trimEnd('/')}/chapter-list/", referer = "${config.site}/novel-list/")
        return listPage.select("div.ch-list a.ch-link")
            .mapNotNull { link ->
                val href = link.attr("href").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                absolute(href) to link.text().replace("~ ", "").trim().ifBlank { "Chapter" }
            }
            .asReversed()
            .mapIndexed { index, (url, title) -> OnlineChapter(index = index, title = title, url = url) }
    }

    override suspend fun fetchChapterText(url: String): String =
        document(url).selectFirst("div.par").readableText()

    private fun parseNovels(page: Document): List<OnlineBook> =
        page.select("div.box.wide").mapNotNull { element ->
            val link = element.selectFirst("a.list-title") ?: return@mapNotNull null
            book(
                title = link.text(),
                url = link.attr("href"),
                coverUrl = element.selectFirst("amp-img")
                    ?.attr("src")
                    ?.takeIf { it.isNotEmpty() && it != NO_IMAGE }
            )
        }

    private fun parseSuggestions(root: JsonObject): List<OnlineBook> {
        val results = root["items"]?.jsonArray?.firstOrNull()?.jsonObject?.get("results")
            ?.jsonArray
            ?: return emptyList()
        return results.mapNotNull { item ->
            val entry = item.jsonObject
            book(
                title = entry.string("title")?.replace(STRONG_TAGS, "") ?: return@mapNotNull null,
                url = entry.string("permalink") ?: return@mapNotNull null,
                coverUrl = entry.string("thumbnail")
            )
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private companion object {
        val json = Json
        val STRONG_TAGS = Regex("</?strong>")
        const val NO_IMAGE = "https://www.mtlnovel.net/no-image.jpg.webp"
    }
}
