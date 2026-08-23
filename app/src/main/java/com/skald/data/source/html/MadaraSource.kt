/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'multisrc/madara/template.ts' (MIT).

package com.skald.data.source.html

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.jsoup.nodes.Document

/**
 * The Madara WordPress theme, which the great majority of translation sites run
 * on. One instance per site; everything that varies between them lives in
 * [SiteConfig] — including `useNewChapterEndpoint`, which picks between the
 * theme's two mutually exclusive chapter-list endpoints.
 */
class MadaraSource(config: SiteConfig) : HtmlSource(config) {

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseNovels(document("${config.site}/page/1/?s=&post_type=wp-manga&m_orderby=views"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseNovels(document("${config.site}/page/1/?s=${encode(query)}&post_type=wp-manga"))

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val novelPage = document(book.url)
        val listing = chapterListing(book.url, novelPage) ?: novelPage
        val chapters = listing.select(".wp-manga-chapter").mapNotNull { element ->
            val link = element.selectFirst("a") ?: return@mapNotNull null
            val href = link.attr("href").trim()
            if (href.isEmpty() || href == "#") return@mapNotNull null
            val locked = element.className().contains("premium-block")
            val title = link.text().trim().ifBlank { "Chapter" }
            absolute(href) to if (locked) "🔒 $title" else title
        }
        // The theme lists newest first; reading order is the reverse.
        return chapters.asReversed().mapIndexed { index, (url, title) ->
            OnlineChapter(index = index, title = title, url = url)
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        return CONTENT_SELECTORS.firstNotNullOfOrNull { selector ->
            page.selectFirst(selector).readableText().takeIf { it.isNotBlank() }
        } ?: ""
    }

    /**
     * Chapters live behind an AJAX call rather than in the novel page. The theme
     * has two versions of it: the newer per-novel endpoint, and the older
     * admin-ajax action keyed by the numeric novel id. Null means neither
     * answered and the novel page itself still has to be scraped.
     */
    private fun chapterListing(novelUrl: String, novelPage: Document): Document? = runCatching {
        if (config.flag("useNewChapterEndpoint")) {
            post("${novelUrl.trimEnd('/')}/ajax/chapters/", emptyMap(), referer = novelUrl)
        } else {
            val novelId = novelPage.selectFirst(".rating-post-id")?.attr("value")
                ?: novelPage.selectFirst("#manga-chapters-holder")?.attr("data-id")
                ?: return null
            post(
                "${config.site}/wp-admin/admin-ajax.php",
                mapOf("action" to "manga_get_chapters", "manga" to novelId),
                referer = novelUrl
            )
        }
    }.getOrNull()?.takeIf { it.select(".wp-manga-chapter").isNotEmpty() }

    private fun parseNovels(page: Document): List<OnlineBook> {
        page.select(".manga-title-badges").remove()
        return page.select(".page-item-detail, .c-tabs-item__content").mapNotNull { element ->
            val titleNode = element.selectFirst(".post-title") ?: return@mapNotNull null
            book(
                title = titleNode.text(),
                url = titleNode.selectFirst("a")?.attr("href").orEmpty(),
                coverUrl = element.selectFirst("img").imageUrl()
            )
        }
    }

    private companion object {
        val CONTENT_SELECTORS = listOf(
            ".text-left", ".text-right", ".entry-content", ".reading-content",
            ".c-blog-post > div > div:nth-child(2)"
        )
    }
}
