/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'multisrc/readwn/template.ts' (MIT).

package com.skald.data.source.html

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.jsoup.nodes.Document

/**
 * Readwn-family sites (Wuxiabox, Ltnovel, FanMTL, …) — an "Empire CMS" layout
 * with a uniform `/list/…` browse grid, an old-school POST search endpoint and
 * chapter URLs numbered `<slug>_N.html`.
 */
class ReadwnSource(config: SiteConfig) : HtmlSource(config) {

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseNovels(document("${config.site}/list/all/all-newstime-0.html"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val page = post(
            "${config.site}/e/search/index.php",
            mapOf("show" to "title", "tempid" to "1", "tbname" to "news", "keyboard" to query),
            referer = "${config.site}/search.html"
        )
        return parseNovels(page)
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        val chapters = page.select(".chapter-list li").mapIndexedNotNull { index, item ->
            val link = item.selectFirst("a") ?: return@mapIndexedNotNull null
            val href = link.attr("href").trim()
            val title = link.selectFirst(".chapter-title")?.text()?.trim()
                ?: link.text().trim()
            if (href.isEmpty() || title.isEmpty()) return@mapIndexedNotNull null
            OnlineChapter(index = index, title = title, url = absolute(href))
        }
        // Lazy sites only render part of the list while the header shows the
        // real total; the missing tails follow a predictable URL pattern.
        val listed = page.selectFirst(".header-stats")?.select("span > strong")
            ?.firstOrNull()?.text()?.trim()?.toIntOrNull() ?: return chapters
        if (listed <= chapters.size) return chapters

        val novelPath = book.url.removePrefix(config.site).ifBlank { return chapters }
        val lastNumber = chapters.lastOrNull()?.url?.let { CHAPTER_NO.find(it)?.groupValues?.get(1)?.toIntOrNull() }
        var index = chapters.size
        return buildList {
            addAll(chapters)
            for (number in (lastNumber ?: chapters.size) + 1..listed) {
                add(
                    OnlineChapter(
                        index = index++,
                        title = "Chapter $number",
                        url = absolute(novelPath.replace(".html", "_$number.html"))
                    )
                )
            }
        }
    }

    override suspend fun fetchChapterText(url: String): String =
        document(url).selectFirst(".chapter-content").readableText()

    private fun parseNovels(page: Document): List<OnlineBook> =
        page.select("li.novel-item").mapNotNull { item ->
            book(
                title = item.selectFirst("h4")?.text().orEmpty(),
                url = item.selectFirst("a")?.attr("href").orEmpty(),
                coverUrl = item.selectFirst(".novel-cover > img").imageUrl()
            )
        }

    private companion object {
        val CHAPTER_NO = Regex("_(\\d+)\\.html")
    }
}
