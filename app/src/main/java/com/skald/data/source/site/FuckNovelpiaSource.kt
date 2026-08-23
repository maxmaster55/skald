/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/fucknovelpia.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.jsoup.nodes.Document

/**
 * Plain PHP front over scraped Novelpia mirrors: `search.php` drives both
 * browse and search, novel pages carry an explicit `#chapter-list`.
 */
class FuckNovelpiaSource : HtmlSource(
    SiteConfig(id = "FuckNovelpia", name = "FuckNovelpia", baseUrl = "https://fucknovelpia.com/")
) {

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}search.php?q=&sort=popularity"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return parseListing(document("${config.site}search.php?q=${encode(term)}&sort=newest"))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> =
        document(book.url).select("#chapter-list li").mapIndexedNotNull { index, row ->
            val anchor = row.selectFirst("a") ?: return@mapIndexedNotNull null
            val href = anchor.attr("href").trim()
            val name = row.selectFirst(".chapter-item-main")?.text()?.trim()
            if (href.isEmpty() || name.isNullOrEmpty()) return@mapIndexedNotNull null
            val suffix = if (row.selectFirst(".chapter-item-flag") != null) " [IMG]" else ""
            OnlineChapter(index = index, title = name + suffix, url = absolute(href))
        }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        val reader = page.selectFirst(".reader") ?: return ""
        reader.select(".reader-nav, script, style").remove()
        return reader.readableText()
    }

    private fun parseListing(page: Document): List<OnlineBook> {
        val seen = mutableSetOf<String>()
        return page.select(".card-book a").mapNotNull { element ->
            val href = element.attr("href").trim()
            if (href.isEmpty() || !seen.add(href)) return@mapNotNull null
            val img = element.selectFirst("img")
            book(
                title = img?.attr("alt")?.takeIf { it.isNotBlank() }
                    ?: element.selectFirst(".title")?.text()?.trim().orEmpty(),
                url = href,
                coverUrl = img.imageUrl()
            )
        }
    }
}
