/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/faqwikius.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.jsoup.nodes.Document

/**
 * Single listing page holds the whole catalogue; search is that page filtered
 * locally by title. Novel pages carry a WordPress "list category posts"
 * chapter block.
 */
class FaqWikiUsSource : HtmlSource(
    SiteConfig(id = "FWK.US", name = "Faq Wiki", baseUrl = "https://faqwiki.us/novel")
) {

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document(config.site))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim().lowercase()
        if (term.isEmpty()) return emptyList()
        return parseListing(document(config.site)).filter { it.title.lowercase().contains(term) }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        return page.select(".lcp_catlist li a").mapIndexedNotNull { index, anchor ->
            val href = anchor.attr("href").trim()
            if (href.isEmpty()) return@mapIndexedNotNull null
            OnlineChapter(index = index, title = anchor.text().trim(), url = absolute(href))
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        page.select(".entry-content span, .entry-content div, script").remove()
        return page.selectFirst(".entry-content").readableText()
    }

    private fun parseListing(page: Document): List<OnlineBook> =
        page.select(".plt-page-item").mapNotNull { element ->
            val name = element.text().replace("Novel – All Chapters", "").trim()
            // The CDN appends processing hints to the lazy image attribute.
            val cover = (
                element.selectFirst("img")?.attr("data-ezsrc")?.substringBefore("?ezimgfmt")
                    ?: element.selectFirst("img")?.attr("src")
                )?.trim()?.takeIf { it.isNotEmpty() }
            val href = element.selectFirst("a")?.attr("href")?.trim()?.replaceFirst("tp:", "tps:")
            if (href.isNullOrEmpty()) return@mapNotNull null
            book(title = name, url = href, coverUrl = cover?.let { absolute(it) })
        }
}
