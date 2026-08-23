/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/skythewood.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter

/**
 * Skythewood Translations is a Blogspot blog: the finished-projects page lists
 * every novel as plain anchors, each novel page is itself the table of
 * contents, and "Volume" headings prefix their following chapter links.
 */
class SkyTheWoodSource : HtmlSource(
    SiteConfig(id = "skythewoodtranslations", name = "Skythewood Translations", baseUrl = "https://skythewood.blogspot.com")
) {
    override suspend fun fetchPopular(): List<OnlineBook> = doneProjects()

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return doneProjects().filter { it.title.contains(term, ignoreCase = true) }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val body = document(book.url).selectFirst(".post-body") ?: return emptyList()

        var lastVolume: String? = null
        val chapters = mutableListOf<OnlineChapter>()
        // Walk every element in document order so volume headings are seen
        // before the chapter links they belong to.
        body.select("*").forEach { element ->
            if (element.tagName() == "a") {
                val href = element.attr("href")
                val name = element.text().trim()
                if (!href.contains("skythewood") || name.isEmpty()) return@forEach
                val title = lastVolume?.let { "$it - $name" } ?: name
                chapters += OnlineChapter(index = chapters.size, title = title, url = absolute(href))
            } else {
                val own = element.ownText().trim()
                if (own.startsWith("Volume")) lastVolume = own
            }
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String =
        document(url).selectFirst(".post-body").readableText()

    /** The done page mixes aliases for the same project; dedupe by target URL. */
    private fun doneProjects(): List<OnlineBook> {
        val body = document("${config.site}/p/done.html").selectFirst(".post-body")
            ?: return emptyList()
        val byHref = LinkedHashMap<String, Pair<String, String?>>() // href -> (first alias, cover)
        var lastImage: String? = null
        body.select("img, a[href]").forEach { element ->
            if (element.tagName() == "img") {
                element.attr("src").takeIf { it.isNotBlank() }?.let { lastImage = it }
                return@forEach
            }
            val href = element.attr("href")
            val name = element.text().trim()
            if (name.isEmpty() || !href.contains("skythewood.blogspot.") || !href.contains("/p/")) {
                return@forEach
            }
            byHref.putIfAbsent(href.replace("http://", "https://"), name to absolute(lastImage.orEmpty()))
        }
        return byHref.entries.mapNotNull { (href, meta) ->
            book(title = meta.first, url = href, coverUrl = meta.second)
        }
    }
}
