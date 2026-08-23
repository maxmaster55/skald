/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/pawread.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter

/**
 * PawRead's pages are machine-generated soup (chapter rows carry their id in an
 * onclick handler, dates and titles are nested spans), which is why the upstream
 * plugin parses with a state machine. The same signals fall out of targeted
 * selectors without the ceremony.
 */
class PawReadSource : HtmlSource(
    SiteConfig(id = "pawread", name = "PawRead", baseUrl = "https://m.pawread.com/")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}/list/click/?page=1"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseListing(document("${config.site}/search/?keywords=${encode(query)}&page=1"))

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        val slash = if (book.remoteId.endsWith("/")) "" else "/"
        val chapters = mutableListOf<OnlineChapter>()
        page.select("div.item-box").forEach { box ->
            val id = ONCLICK_ID.find(box.attr("onclick"))?.value ?: return@forEach
            // Outermost span carries the date, its nested span the chapter name.
            val outerSpan = box.selectFirst("span") ?: return@forEach
            val name = outerSpan.selectFirst("span")?.text()?.trim()
                ?.ifBlank { null } ?: return@forEach
            chapters += OnlineChapter(
                index = chapters.size,
                title = name,
                url = absolute("${book.remoteId}$slash$id.html")
            )
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String {
        val main = document(url).selectFirst("div.main") ?: return ""
        // Drop ad text nodes (and their direct host element) by keyword.
        main.select("*").filter { element ->
            element.ownText().isNotBlank() &&
                WATERMARKS.any { element.ownText().contains(it, ignoreCase = true) }
        }.forEach { it.remove() }
        return main.readableText()
    }

    private fun parseListing(page: org.jsoup.nodes.Document): List<OnlineBook> =
        page.select(".list-comic, .itemBox").mapNotNull { row ->
            val link = row.selectFirst("a.txtA") ?: row.selectFirst("a.title") ?: return@mapNotNull null
            // /book/{id}/{slug} — only the first two segments address the novel.
            val path = link.attr("href").split('/').filter { it.isNotEmpty() }.take(2)
                .joinToString("/")
            book(title = link.text(), url = "/$path", coverUrl = row.selectFirst("img").imageUrl())
        }

    private companion object {
        val ONCLICK_ID = Regex("""\d+""")
        val WATERMARKS = listOf("pawread", "tinyurl", "bit.ly")
    }
}
