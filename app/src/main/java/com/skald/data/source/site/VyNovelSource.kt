/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/vynovel.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter

/**
 * VyNovel: one search endpoint serves browse and search alike; the novel page's
 * chapter list is a flat anchor list whose ids (not hrefs) address chapters,
 * listed newest-first.
 */
class VyNovelSource : HtmlSource(
    SiteConfig(id = "vynovel", name = "VyNovel", baseUrl = "https://vynovel.com")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}/search?sort=viewed&page=1"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        if (query.isBlank()) return emptyList()
        return parseListing(document("${config.site}/search?q=${encode(query)}&page=1"))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val rows = document("${config.site}/novel/${book.remoteId}").select("div.list-group > a")
        val total = rows.size
        // Rows run newest -> oldest; flip so readers start at chapter 1.
        return rows.mapIndexedNotNull { position, row ->
            val name = row.selectFirst("span")?.text()?.trim()?.ifBlank { null } ?: return@mapIndexedNotNull null
            val id = DIGITS.find(row.attr("id"))?.value ?: return@mapIndexedNotNull null
            OnlineChapter(
                index = total - position,
                title = name,
                url = absolute("/read/${book.remoteId}/$id")
            )
        }.asReversed().mapIndexed { index, chapter -> chapter.copy(index = index) }
    }

    override suspend fun fetchChapterText(url: String): String =
        document(url).selectFirst(".content").readableText()

    private fun parseListing(page: org.jsoup.nodes.Document): List<OnlineBook> =
        page.select("div.comic-item > a").mapNotNull { link ->
            book(
                title = link.selectFirst("div.comic-title")?.text()?.trim().orEmpty(),
                url = link.attr("href").removePrefix("/novel/"),
                coverUrl = link.selectFirst("div.comic-image")?.attr("data-background-image")
                    ?.takeIf { it.isNotBlank() }?.let { absolute(it) }
            )
        }

    private companion object {
        val DIGITS = Regex("""\d+""")
    }
}
