/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/readfrom.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter

/**
 * Read From Net hosts scanned-and-corrected public domain books, split across
 * reader pages: the novel page itself is chapter 1 and `div.pages` links to the
 * rest. Search hits a small JSON-less endpoint that renders result cards.
 */
class ReadFromSource : HtmlSource(
    SiteConfig(id = "readfrom", name = "Read From Net", baseUrl = "https://readfrom.net/")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}/allbooks/page/1"), listing = false)

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        if (query.isBlank()) return emptyList()
        return parseListing(
            document("${config.site}/build_in_search/?q=${encode(query)}"),
            listing = true
        )
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        val chapters = mutableListOf(
            OnlineChapter(index = 0, title = "1", url = book.url)
        )
        page.selectFirst("div.pages")?.select("> a")?.forEach { link ->
            val href = link.attr("href")
            if (href.isEmpty()) return@forEach
            val path = absolute(href).removePrefix(config.site)
            if (path.isEmpty() || path == book.remoteId) return@forEach
            chapters += OnlineChapter(index = chapters.size, title = link.text().trim(), url = absolute(href))
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        // Empty spacer spans and stray centered widgets are not story text.
        page.select("#textToRead > span:empty, #textToRead > center").remove()
        return page.selectFirst("#textToRead").readableText()
    }

    private fun parseListing(page: org.jsoup.nodes.Document, listing: Boolean): List<OnlineBook> =
        page.select((if (listing) "div.text" else "#dle-content") + " > article.box").mapNotNull { element ->
            val titleLink = element.selectFirst("h2.title a") ?: return@mapNotNull null
            book(
                title = element.selectFirst("h2.title")?.text().orEmpty(),
                url = "/" + titleLink.attr("href").trimStart('/'),
                coverUrl = element.selectFirst("img").imageUrl(),
                author = element.select("a[title^=Book author - ]").text().trim()
            )
        }
}
