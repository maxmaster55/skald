/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/rainofsnow.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter

/**
 * Rainofsnow paginates its chapter lists inside each novel page, so gathering a
 * full table of contents means walking /page/N until it runs dry.
 */
class RainofsnowSource : HtmlSource(
    SiteConfig(id = "rainofsnow", name = "Rainofsnow", baseUrl = "https://rainofsnow.com/")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}/novels/page/1"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseListing(document("${config.site}/?s=${encode(query)}"))

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val firstPage = document(book.url)
        val chapters = mutableListOf<OnlineChapter>()
        collectChapters(firstPage, chapters)

        // Later chapter pages advertise themselves as /page/N links.
        val lastPage = PAGE_LINK.findAll(firstPage.outerHtml())
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .maxOrNull() ?: 1
        for (page in 2..lastPage.coerceAtMost(MAX_PAGES)) {
            val next = runCatching { document("${book.url}/page/$page/") }.getOrNull() ?: break
            val sizeBefore = chapters.size
            collectChapters(next, chapters)
            if (chapters.size == sizeBefore) break
        }
        return chapters.mapIndexed { index, chapter -> chapter.copy(index = index) }
    }

    override suspend fun fetchChapterText(url: String): String =
        document(url).selectFirst(".content").readableText()

    private fun collectChapters(page: org.jsoup.nodes.Document, into: MutableList<OnlineChapter>) {
        page.select("#chapter .march1 li").forEach { row ->
            val link = row.selectFirst("a") ?: return@forEach
            val href = link.attr("href").removePrefix(config.site).trimEnd('/')
            if (href.isEmpty()) return@forEach
            into += OnlineChapter(
                index = into.size,
                title = row.selectFirst(".chapter")?.text()?.trim()?.ifBlank { "Chapter" } ?: "Chapter",
                url = absolute(href)
            )
        }
    }

    private fun parseListing(page: org.jsoup.nodes.Document): List<OnlineBook> =
        page.select(".minbox").mapNotNull { element ->
            book(
                title = element.selectFirst("h3")?.text().orEmpty(),
                url = element.selectFirst("h3 > a")?.attr("href")
                    ?.removePrefix(config.site)?.trimEnd('/').orEmpty(),
                coverUrl = element.selectFirst("img").imageUrl()
            )
        }

    private companion object {
        const val MAX_PAGES = 50
        val PAGE_LINK = Regex("""/page/(\d+)/""")
    }
}
