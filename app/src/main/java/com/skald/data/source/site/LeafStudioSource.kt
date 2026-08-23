/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/leafstudio.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.jsoup.nodes.Document

/** Small custom theme: one `/novels` grid, chapter links reversed to reading order. */
class LeafStudioSource : HtmlSource(
    SiteConfig(id = "LeafStudio", name = "LeafStudio", baseUrl = "https://leafstudio.site/")
) {

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document(absolute("novels")))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return parseListing(document(absolute("novels?search=${encode(term)}&type=&language=&status=&sort=")))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> =
        document(book.url).select("a.free_chap.chap")
            .asReversed()
            .mapIndexedNotNull { index, anchor ->
                val href = anchor.attr("href").trim()
                if (href.isEmpty()) return@mapIndexedNotNull null
                OnlineChapter(
                    index = index,
                    title = anchor.text().trim().ifBlank { "Chapter ${index + 1}" },
                    url = absolute(href)
                )
            }

    override suspend fun fetchChapterText(url: String): String =
        document(url).select("article > p.chapter_content")
            .mapNotNull { paragraph ->
                paragraph.readableText().takeIf { it.isNotBlank() }
            }
            .joinToString("\n\n")

    private fun parseListing(page: Document): List<OnlineBook> =
        page.select("a.novel-item").mapNotNull { anchor ->
            book(
                title = anchor.selectFirst("p.novel-item-title")?.text()?.trim().orEmpty(),
                url = anchor.attr("href"),
                coverUrl = anchor.selectFirst("img.novel-item-Cover").imageUrl()
            )
        }
}
