/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/peachpuff.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.json.JSONArray
import org.jsoup.nodes.Document

/**
 * Peach Puff Translations is a static WordPress export: the front page lists
 * every novel, search filters that list locally, and chapter pages are plain
 * entry-content posts. Covers come from a WP REST media lookup keyed by page.
 */
class PeachPuffSource : HtmlSource(
    SiteConfig(id = "peachpuff", name = "Peach Puff Translations", baseUrl = "https://peachpuff.in/")
) {
    private var coversCache: Map<String, String>? = null

    override suspend fun fetchPopular(): List<OnlineBook> {
        val novels = parseNovelLinks(document(config.site))
        val covers = runCatching { coverMap() }.getOrDefault(emptyMap())
        return novels.map { novel -> novel.copy(coverUrl = covers[novel.remoteId] ?: novel.coverUrl) }
    }

    /** The site has no server-side search; filter the catalogue by name. */
    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        fetchPopular().filter { it.title.contains(query.trim(), ignoreCase = true) }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        return page.select(".lcp_catlist li a").mapIndexedNotNull { index, link ->
            val href = link.attr("href").trim()
            if (href.isEmpty()) return@mapIndexedNotNull null
            OnlineChapter(index = index, title = link.text().trim().ifBlank { "Chapter" }, url = absolute(href))
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        page.select(".category-post-dropdown-container, script, style").remove()
        return page.selectFirst(".entry-content").readableText()
    }

    /**
     * Media entries point at their parent page id; the newest image per novel
     * page wins. Failure just means listings without covers.
     */
    private fun coverMap(): Map<String, String> {
        coversCache?.let { return it }
        val pages = JSONArray(fetchString("$site/wp-json/wp/v2/pages?per_page=100&_fields=id,link"))
        val media = JSONArray(fetchString("$site/wp-json/wp/v2/media?per_page=100&_fields=id,post,source_url"))

        val pagePaths = HashMap<Int, String>()
        for (i in 0 until pages.length()) {
            val page = pages.getJSONObject(i)
            val path = page.optString("link").removePrefix(site).trimEnd('/')
            if (path.isNotEmpty()) pagePaths[page.getInt("id")] = "/$path"
        }
        val covers = HashMap<String, String>()
        val items = (0 until media.length()).map { media.getJSONObject(it) }
            .sortedBy { it.optLong("id") }
        for (item in items) {
            val post = item.optInt("post", -1)
            val path = pagePaths[post] ?: continue
            covers.putIfAbsent(path, item.optString("source_url"))
        }
        coversCache = covers
        return covers
    }

    private fun parseNovelLinks(page: Document): List<OnlineBook> =
        page.select("ul.wp-block-list li a[title]").mapNotNull { link ->
            book(
                title = link.attr("title").ifBlank { link.text() },
                url = link.attr("href").removePrefix(site).trimEnd('/')
            )
        }

    private val site get() = config.site + "/"
}
