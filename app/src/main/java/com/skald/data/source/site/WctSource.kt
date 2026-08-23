/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/wct.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter

/**
 * Witch Cult Translations hosts exactly one work — the Re:Zero web novel fan
 * translation — whose /table-of-content page lists Arcs 5+ as plain link lists.
 */
class WctSource : HtmlSource(
    SiteConfig(id = "witchculttranslation", name = "Witch Cult Translations", baseUrl = "https://witchculttranslation.com")
) {
    private val theNovel: OnlineBook by lazy {
        OnlineBook(
            sourceId = config.id,
            remoteId = TOC_PATH,
            title = "Re:Zero kara Hajimeru Isekai Seikatsu",
            author = "Tappei Nagatsuki",
            coverUrl = runCatching {
                document(config.site).select(".entry-content h1 img").lastOrNull()?.attr("src")?.let { absolute(it) }
            }.getOrNull(),
            url = absolute(TOC_PATH)
        )
    }

    override suspend fun fetchPopular(): List<OnlineBook> = listOf(theNovel)

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        if (normalize(theNovel.title).contains(normalize(query))) listOf(theNovel) else emptyList()

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val content = document(book.url).selectFirst(".entry-content") ?: return emptyList()

        var currentArc = 0
        val chapters = mutableListOf<OnlineChapter>()
        for (element in content.children()) {
            when (element.tagName()) {
                "h1", "h2" -> {
                    val text = element.text().trim()
                    ARC_NUMBER.find(text)?.let { currentArc = it.groupValues[1].toInt(); continue }
                    if (text.startsWith("Side Content", ignoreCase = true)) break
                    continue
                }
                "ul" -> if (currentArc < 5) continue
                else -> continue
            }
            for (link in element.select("li > a")) {
                val href = link.attr("href")
                val name = link.text().trim()
                if (!href.matches(ON_SITE) || name.isEmpty()) continue
                chapters += OnlineChapter(
                    index = chapters.size,
                    title = "Arc $currentArc, $name",
                    url = absolute(href)
                )
            }
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        val title = page.selectFirst("h1.entry-title")?.text()?.trim().orEmpty()
        page.select("#patreon-snippet, .sharedaddy, .jp-relatedposts, #jp-post-flair").remove()
        val body = page.selectFirst(".entry-content")?.readableText().orEmpty()
        // textOf already prefixes chapter titles; keep only the body here.
        return body.ifEmpty { title }
    }

    private fun normalize(value: String): String =
        value.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }

    private companion object {
        const val TOC_PATH = "/table-of-content"
        val ARC_NUMBER = Regex("""^Arc\s+(\d+)""", RegexOption.IGNORE_CASE)
        val ON_SITE = Regex("""^https?://(?:www\.)?witchculttranslation\.com/""", RegexOption.IGNORE_CASE)
    }
}
