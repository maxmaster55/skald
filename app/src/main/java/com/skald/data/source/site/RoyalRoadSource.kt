/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/royalroad.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.json.JSONArray

/**
 * Royal Road embeds its whole table of contents as JSON inside
 * `window.chapters` on every fiction page — far sturdier than scraping the
 * paginated widget. Search and browse share one search endpoint.
 */
class RoyalRoadSource : HtmlSource(
    SiteConfig(id = "royalroad", name = "Royal Road", baseUrl = "https://www.royalroad.com/")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}/fictions/search?page=1&orderBy=popularity"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        if (query.isBlank()) return emptyList()
        return parseListing(
            document("${config.site}/fictions/search?page=1&title=${encode(query)}&globalFilters=true")
        )
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val raw = fetchString(book.url)
        val payload = CHAPTERS_JSON.find(raw)?.groupValues?.get(1) ?: return emptyList()
        val entries = runCatching { JSONArray(payload) }.getOrNull() ?: return emptyList()
        return (0 until entries.length()).mapNotNull { i ->
            val entry = entries.getJSONObject(i)
            val url = entry.optString("url")
            if (url.isEmpty()) return@mapNotNull null
            // /fiction/{id}/{slug}/chapter/{id}/{slug} -> short form; the site redirects.
            val parts = url.split('/')
            val path = listOfNotNull(parts.getOrNull(1), parts.getOrNull(2), parts.getOrNull(4), parts.getOrNull(5))
                .joinToString("/")
            OnlineChapter(
                index = entry.optInt("order", i),
                title = entry.optString("title").ifBlank { "Chapter" },
                url = absolute(path)
            )
        }.sortedBy { it.index }.mapIndexed { position, chapter -> chapter.copy(index = position) }
    }

    override suspend fun fetchChapterText(url: String): String {
        // Author note portlets are commentary rather than story text and are skipped.
        return document(url).selectFirst(".chapter-content").readableText()
    }

    private fun parseListing(page: org.jsoup.nodes.Document): List<OnlineBook> =
        page.select(".fiction-list-item").mapNotNull { row ->
            val image = row.selectFirst("img")
            val link = row.selectFirst("a[href]") ?: return@mapNotNull null
            val path = link.attr("href").split('/').filter { it.isNotEmpty() }.take(2).joinToString("/")
            book(
                title = image?.attr("alt")?.trim().orEmpty(),
                url = "/$path",
                coverUrl = image.imageUrl()
            )
        }

    private companion object {
        val CHAPTERS_JSON = Regex("""window\.chapters\s*=\s*(\[.*?\]);""", RegexOption.DOT_MATCHES_ALL)
    }
}
