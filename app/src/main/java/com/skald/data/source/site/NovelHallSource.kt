/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/novelhall.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter

/**
 * Novel Hall: an alphabetical catalogue page for browsing and a plain table
 * layout for search results — two different listing shapes over one site.
 */
class NovelHallSource : HtmlSource(
    SiteConfig(id = "novelhall", name = "Novel Hall", baseUrl = "https://novelhall.com/")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        document(absolute("all2022-1.html")).select("li.btm").mapNotNull { row ->
            val link = row.selectFirst("a") ?: return@mapNotNull null
            book(title = link.text(), url = link.attr("href"))
        }

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val page = document("${config.site}/index.php?s=so&module=book&keyword=${encode(query)}")
        return page.select("table tr").mapNotNull { row ->
            // The name lives in the second column of each result row.
            val link = row.selectFirst("td:nth-child(2) a") ?: return@mapNotNull null
            book(
                title = link.text().replace(Regex("""\s+"""), " "),
                url = link.attr("href")
            )
        }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        return page.select("#morelist ul > li").mapIndexedNotNull { index, row ->
            val link = row.selectFirst("a") ?: return@mapIndexedNotNull null
            val href = link.attr("href").trim()
            if (href.isEmpty()) return@mapIndexedNotNull null
            OnlineChapter(index = index, title = link.text().trim().ifBlank { "Chapter" }, url = absolute(href))
        }
    }

    override suspend fun fetchChapterText(url: String): String =
        document(url).selectFirst("#htmlContent").readableText()
}
