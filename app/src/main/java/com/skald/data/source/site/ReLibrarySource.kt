/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/relibrary.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter

/**
 * Re:Library publishes one static page per novel with an accordion chapter
 * list, plus a hand-maintained index. There is no search endpoint, so search
 * filters that index client-side (upstream scores fuzzy matches; a plain
 * case-insensitive filter keeps the same behaviour for real queries).
 */
class ReLibrarySource : HtmlSource(
    SiteConfig(id = "ReLib", name = "Re:Library", baseUrl = "https://re-library.com")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        parseIndexPage(document("${config.site}/translations/most-popular/"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return parseTranslationsIndex().filter { it.title.contains(term, ignoreCase = true) }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        if (page.selectFirst("header.entry-header .entry-title")?.text()?.trim() == "404 – Page not found") {
            throw IllegalStateException("Novel not found at ${book.url}.")
        }
        var index = 0
        return page.select(".entry-content > div.su-accordion").flatMap { accordion ->
            accordion.select("li > a").mapNotNull { link ->
                val href = link.attr("href").trim()
                if (href.isEmpty() || link.text().isBlank()) return@mapNotNull null
                OnlineChapter(index = index++, title = link.text().trim(), url = absolute(href))
            }
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val entry = document(url).selectFirst(".entry-content") ?: return ""
        // The page is wrapped in PageLink navigation blocks; keep only the body
        // between the header block (PageLink followed by <hr>) and the footer
        // block (<hr> followed by PageLink).
        val children = entry.children()
        var start = 0
        var end = children.size
        for (i in children.indices) {
            val child = children[i]
            if (!child.hasClass("PageLink")) continue
            val next = children.getOrNull(i + 1)
            val previous = children.getOrNull(i - 1)
            if (start == 0 && next != null && next.tagName() == "hr") {
                start = i + 2
            } else if (previous != null && previous.tagName() == "hr") {
                end = i - 1
            }
        }
        return children.subList(start.coerceAtMost(end), end)
            .joinToString("\n\n") { it.readableText() }
            .trim()
    }

    private fun parseIndexPage(page: org.jsoup.nodes.Document): List<OnlineBook> =
        page.select(".entry-content > ol > li").mapNotNull { row ->
            book(
                title = row.selectFirst("h3 > a")?.text().orEmpty(),
                url = row.selectFirst("table td a")?.attr("href").orEmpty(),
                coverUrl = row.selectFirst("img").imageUrl()
            )
        }

    private fun parseTranslationsIndex(): List<OnlineBook> {
        val page = document("${config.site}/translations/")
        return page.select("article article").mapNotNull { entry ->
            book(
                title = entry.selectFirst("h4")?.text().orEmpty(),
                url = entry.selectFirst("a")?.attr("href").orEmpty(),
                coverUrl = entry.selectFirst("img").imageUrl()
            )
        }
    }
}
