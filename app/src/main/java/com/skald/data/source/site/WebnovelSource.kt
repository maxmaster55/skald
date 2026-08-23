/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/webnovel.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter

/**
 * Qidian's English portal. Browse pages are server-rendered lists; the chapter
 * catalog is a separate page grouped into volumes, and locked chapters carry a
 * lock glyph that we surface in the title.
 */
class WebnovelSource : HtmlSource(
    SiteConfig(id = "webnovel", name = "Webnovel", baseUrl = "https://www.webnovel.com")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}/stories/novel?orderBy=1&pageIndex=1"), category = true)

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        if (query.isBlank()) return emptyList()
        return parseListing(
            document("${config.site}/search?keywords=${encode(query)}&pageIndex=1"),
            category = false
        )
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val catalog = document("${config.site}${book.remoteId}/catalog")
        val chapters = mutableListOf<OnlineChapter>()
        for (volumeItem in catalog.select(".volume-item")) {
            // The volume heading is the only "Volume N" text in the block.
            val volume = VOLUME.find(volumeItem.text())?.groupValues?.get(1)
                ?.let { "Volume $it" } ?: "Unknown Volume"
            for (row in volumeItem.select("li")) {
                val anchor = row.selectFirst("a") ?: continue
                val href = anchor.attr("href").trim()
                if (href.isEmpty()) continue
                val title = anchor.attr("title").ifBlank { anchor.text() }.trim().ifBlank { "Chapter" }
                val locked = row.select("svg").isNotEmpty()
                chapters += OnlineChapter(
                    index = chapters.size,
                    title = "$volume: $title${if (locked) " 🔒" else ""}",
                    url = absolute(href)
                )
            }
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        page.select(".para-comment").remove()
        val heading = page.selectFirst(".cha-tit")?.readableText().orEmpty()
        val body = page.selectFirst(".cha-words")?.readableText()?.takeIf { it.isNotBlank() }
            ?: page.selectFirst("._content")?.readableText().orEmpty()
        return listOf(heading, body).filter { it.isNotBlank() }.joinToString("\n\n")
    }

    private fun parseListing(page: org.jsoup.nodes.Document, category: Boolean): List<OnlineBook> =
        page.select(if (category) ".j_category_wrapper li" else ".j_list_container li").mapNotNull { row ->
            val thumb = row.selectFirst(".g_thumb") ?: return@mapNotNull null
            book(
                title = thumb.attr("title"),
                url = thumb.attr("href"),
                coverUrl = thumb.selectFirst("img").imageUrl()
            )
        }

    private companion object {
        val VOLUME = Regex("""Volume\s+(\d+)""")
    }
}
