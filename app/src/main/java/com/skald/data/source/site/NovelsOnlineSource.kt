/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/NovelOnline.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter

/**
 * NovelsOnline: browsing hits a public "top novels" page while searching goes
 * through a POST form endpoint that renders the same result cards.
 */
class NovelsOnlineSource : HtmlSource(
    SiteConfig(id = "NO.net", name = "novelsOnline", baseUrl = "https://novelsonline.org")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}/top-novel/1"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseListing(
            post(
                "${config.site}/detailed-search",
                mapOf("keyword" to query, "search" to "1"),
                referer = config.site
            )
        )

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        return page.select("ul.chapter-chs > li > a").mapIndexedNotNull { index, link ->
            val href = link.attr("href").trim()
            if (href.isEmpty()) return@mapIndexedNotNull null
            OnlineChapter(index = index, title = link.text().trim().ifBlank { "Chapter" }, url = absolute(href))
        }
    }

    override suspend fun fetchChapterText(url: String): String =
        document(url).selectFirst("#contentall").readableText()

    private fun parseListing(page: org.jsoup.nodes.Document): List<OnlineBook> =
        page.select(".top-novel-block").mapNotNull { element ->
            book(
                title = element.selectFirst("h2")?.text().orEmpty(),
                url = element.selectFirst("h2 a")?.attr("href").orEmpty().removePrefix(config.site),
                coverUrl = element.selectFirst(".top-novel-cover img").imageUrl()
            )
        }
}
