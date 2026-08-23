/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/scribblehub.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter

/**
 * Scribble Hub: WordPress search listings on top, and a table of contents that
 * only arrives through the theme's admin-ajax pagination endpoint.
 */
class ScribbleHubSource : HtmlSource(
    SiteConfig(id = "scribblehub", name = "Scribble Hub", baseUrl = "https://www.scribblehub.com/")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}/series-finder/?sf=1&sort=ratings&order=desc&pg=1"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        if (query.isBlank()) return emptyList()
        return parseListing(document("${config.site}/?s=${encode(query)}&post_type=fictionposts"))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        // remoteId looks like series/{id}/{slug}; the ajax endpoint wants the id.
        val postId = book.remoteId.split('/').getOrNull(1) ?: return emptyList()
        val payload = post(
            "${config.site}/wp-admin/admin-ajax.php",
            mapOf(
                "action" to "wi_getreleases_pagination",
                "pagenum" to "-1",
                "mypostid" to postId
            ),
            referer = book.url
        )
        return payload.select(".toc_w").mapNotNull { row ->
            val link = row.selectFirst("a") ?: return@mapNotNull null
            val href = link.attr("href").removePrefix(config.site)
            if (href.isEmpty()) return@mapNotNull null
            OnlineChapter(
                index = 0,
                title = row.selectFirst(".toc_a")?.text()?.trim()?.ifBlank { null } ?: "Chapter",
                url = absolute(href)
            )
        }.asReversed().mapIndexed { index, chapter -> chapter.copy(index = index) }
    }

    override suspend fun fetchChapterText(url: String): String =
        document(url).selectFirst("div.chp_raw").readableText()

    private fun parseListing(page: org.jsoup.nodes.Document): List<OnlineBook> =
        page.select(".search_main_box").mapNotNull { element ->
            val link = element.selectFirst(".search_title > a") ?: return@mapNotNull null
            book(
                title = link.text(),
                url = link.attr("href").removePrefix(config.site),
                coverUrl = element.selectFirst(".search_img img").imageUrl()
            )
        }
}
