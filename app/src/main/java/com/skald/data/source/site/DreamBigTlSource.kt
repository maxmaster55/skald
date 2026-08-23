/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/dreambigtl.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * Blogger-hosted catalogue: the novel index hides inside the nav menu of a
 * static disclaimer page, each novel is one `/p/…` page carrying its own
 * collapsible chapter panels.
 */
class DreamBigTlSource : HtmlSource(
    SiteConfig(id = "dreambigtl", name = "Dream Big Translations", baseUrl = "https://www.dreambigtl.com/")
) {

    override suspend fun fetchPopular(): List<OnlineBook> {
        val novels = menuNovels(document(absolute("p/disclaimer.html")))
        return (novels.ifEmpty { fallbackNovels() })
            .sortedBy { it.remoteId }
    }

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return parseSearchResults(document(absolute("search?q=${encode(term)}")))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        val links = mutableListOf<Element>()

        // Free Tier collapsible panels hold the downloadable chapters.
        for (panel in page.select(".chapter-panel")) {
            if (panel.selectFirst("summary")?.text()?.trim() != "Free Tier") continue
            links += panel.select("ul li a")
        }

        // Older novels keep a plain "List of Chapters" heading instead.
        if (links.isEmpty()) {
            for (header in page.select("h2, span")) {
                if (!header.text().contains("List of Chapters")) continue
                val sibling = header.nextElementSibling()
                if (sibling != null && sibling.tagName() == "ul") links += sibling.select("li a")
            }
        }

        return links.asReversed().mapIndexedNotNull { index, anchor ->
            val href = anchor.attr("href").trim()
            if (href.isEmpty()) return@mapIndexedNotNull null
            OnlineChapter(
                index = index,
                title = anchor.text().trim().ifBlank { "Chapter ${index + 1}" },
                url = absolute(href)
            )
        }
    }

    override suspend fun fetchChapterText(url: String): String =
        document(url).selectFirst(".post-body").readableText()

    private fun menuNovels(page: Document): List<OnlineBook> =
        page.select("#webify-pro-main-nav-menu > li.has-sub")
            .filter { MENU_CATEGORIES.contains(it.children().firstOrNull()?.text()?.trim()) }
            .flatMap { it.select("ul.sub-menu.m-sub li > a") }
            .mapNotNull { anchor ->
                val href = anchor.attr("href").trim()
                if (href.isEmpty()) return@mapNotNull null
                book(title = anchor.text(), url = href)
            }

    private fun fallbackNovels(): List<OnlineBook> {
        // Nothing matched the menu layout; take every plausible novel page.
        return document(absolute("p/disclaimer.html"))
            .select("a[href]")
            .mapNotNull { anchor ->
                val href = anchor.attr("href")
                if (!href.contains("/p/") || href.contains("disclaimer")) return@mapNotNull null
                book(title = anchor.text(), url = href)
            }
    }

    private fun parseSearchResults(page: Document): List<OnlineBook> =
        page.select(".blog-posts.index-post-wrap .blog-post.hentry.index-post").mapNotNull { row ->
            val anchor = row.selectFirst(".entry-title a") ?: return@mapNotNull null
            val href = anchor.attr("href").trim()
            if (href.isEmpty()) return@mapNotNull null
            book(
                title = anchor.text(),
                url = href,
                coverUrl = row.selectFirst(".entry-image")?.attr("data-image")?.let { absolute(it) }
            )
        }

    private companion object {
        val MENU_CATEGORIES = setOf("New Novels", "Ongoing Novels", "Completed Novels")
    }
}
