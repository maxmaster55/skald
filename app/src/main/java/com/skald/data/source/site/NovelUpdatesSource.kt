/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/novelupdates.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.jsoup.nodes.Document

/**
 * Novel Updates is an index, not a host: its chapter entries point at dozens of
 * external translator sites. The listing side is plain scraping; the chapter
 * reader detects the host platform (WordPress/Blogger) and uses that theme's
 * selectors, falling back to the whole page when neither matches.
 *
 * The upstream plugin also carries ~40 bespoke handlers for single hosts
 * (Patreon posts, ko-fi shadow DOM, React Server Component streams, ...);
 * those need real browser sessions or one-off protocols and are not ported.
 */
class NovelUpdatesSource : HtmlSource(
    SiteConfig(id = "novelupdates", name = "Novel Updates", baseUrl = "https://www.novelupdates.com/")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}series-ranking/?rank=popmonth&pg=1"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseListing(
            document("${config.site}series-finder/?sf=1&sh=${encode(query)}&sort=srank&order=asc&pg=1")
        )

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        val postId = page.selectFirst("input#mypostid")?.attr("value") ?: return emptyList()

        val payload = post(
            "${config.site}wp-admin/admin-ajax.php",
            mapOf(
                "action" to "nd_getchapters",
                "mygrr" to "0",
                "mypostid" to postId
            ),
            referer = book.url
        )
        // Each row hides an internal link before the real off-site chapter URL.
        return payload.select("li.sp_li_chp").mapIndexedNotNull { _, row ->
            val anchors = row.select("a")
            val visible = anchors.firstOrNull { !it.attr("style").contains("none") && it.hasAttr("href") }
            val href = (visible ?: anchors.firstOrNull())?.attr("href")?.trim().orEmpty()
            if (href.isEmpty() || href == "#") return@mapIndexedNotNull null
            val name = visible?.text()?.trim()?.ifBlank { null }
                ?: row.ownText().trim().ifBlank { "Chapter" }
            OnlineChapter(index = 0, title = name, url = absolute(href))
        }.asReversed().mapIndexed { index, chapter -> chapter.copy(index = index) }
    }

    // --- external-host readers --------------------------------------------------

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        when (page.title().trim().lowercase()) {
            in BLOCKED_TITLES -> return ""
        }
        val isWordPress = detectWordPress(page)
        val isBlogger = !isWordPress && detectBlogger(page)

        val bloat = if (isBlogger) BLOGGER_BLOAT else WP_BLOAT
        bloat.forEach { page.select(it).remove() }

        val containers = if (isBlogger) BLOGGER_CONTENT else WP_CONTENT
        val content = containers.firstNotNullOfOrNull { selector ->
            page.selectFirst(selector)?.takeIf { it.text().trim().length > MIN_CONTENT_CHARS }
        }
        if (content != null) return content.readableText()

        // Nothing matched a known theme: strip obvious chrome and take the rest.
        page.body()?.select("nav, header, footer")?.remove()
        return page.body()?.readableText().orEmpty()
    }

    private fun detectWordPress(page: Document): Boolean {
        val generator = page.selectFirst("meta[name=generator]")?.attr("content").orEmpty()
        if (generator.contains("wordpress", ignoreCase = true) ||
            generator.contains("site kit", ignoreCase = true)
        ) return true
        val hasAsset = page.select("[src], link[href]").any {
            val value = if (it.hasAttr("src")) it.attr("src") else it.attr("href")
            value.contains("/wp-content/") || value.contains("/wp-includes/")
        }
        if (hasAsset) return true
        return page.select("script").any {
            val code = it.data()
            code.contains("wp-embed") || code.contains("wp-emoji") || code.contains("wp-block")
        }
    }

    private fun detectBlogger(page: Document): Boolean {
        val generator = page.selectFirst("meta[name=generator]")?.attr("content").orEmpty()
        if (generator.contains("blogger", ignoreCase = true)) return true
        if (page.select("link[href]").any {
                val href = it.attr("href")
                href.contains("blogger.com/feeds", true) ||
                    href.contains("www.blogger.com/static", true) ||
                    href.contains("dyn-css", true)
            }
        ) return true
        return page.select("script").any { it.data().contains("_WidgetManager") }
    }

    private fun parseListing(page: Document): List<OnlineBook> =
        page.select("div.search_main_box_nu").mapNotNull { element ->
            book(
                title = element.selectFirst(".search_title > a")?.text().orEmpty(),
                url = element.selectFirst(".search_title > a")?.attr("href")
                    ?.removePrefix(config.site).orEmpty(),
                coverUrl = element.selectFirst("img").imageUrl()
            )
        }

    private companion object {
        const val MIN_CONTENT_CHARS = 50
        val BLOCKED_TITLES = setOf(
            "bot verification", "just a moment...", "redirecting...",
            "un instant...", "you are being redirected..."
        )
        val WP_BLOAT = listOf(
            ".ad", ".author-avatar", ".chapter-warning", ".entry-meta", ".ezoic-ad",
            ".mb-center", ".modern-footnotes-footnote__note", ".patreon-widget",
            ".post-cats", ".pre-bar", ".sharedaddy", ".sidebar", ".swg-button-v2-light",
            ".wp-block-buttons", ".wp-dark-mode-switcher", ".wp-next-post-navi",
            "#hpk", "#jp-post-flair", "#textbox"
        )
        val WP_CONTENT = listOf(
            ".chapter__content", ".entry-content", ".text_story", ".post-content",
            ".contenta", ".single_post", ".main-content", ".reader-content",
            "#content", "#the-content", "article.post", ".chp_raw"
        )
        val BLOGGER_BLOAT = listOf(".button-container", ".ChapterNav", ".ch-bottom", ".separator")
        val BLOGGER_CONTENT = listOf(".content-post", ".entry-content", ".post-body")
    }
}
