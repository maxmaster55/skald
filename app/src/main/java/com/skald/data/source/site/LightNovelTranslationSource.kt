/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/lightnoveltranslation.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.jsoup.nodes.Document

/** Custom reading platform: `/read` listing, form-posted search, unlock-gated rows. */
class LightNovelTranslationSource : HtmlSource(
    SiteConfig(id = "lightnoveltranslations", name = "Light Novel Translations", baseUrl = "https://lightnovelstranslations.com/")
) {

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}read/page/1?sortby=most-liked"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return parseListing(post("${config.site}read", mapOf("field-search" to term)))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> =
        document(book.url).select("li.chapter-item.unlock").mapIndexedNotNull { index, row ->
            val anchor = row.selectFirst("a") ?: return@mapIndexedNotNull null
            val href = anchor.attr("href").trim()
            if (href.isEmpty()) return@mapIndexedNotNull null
            OnlineChapter(index = index, title = anchor.text().trim(), url = absolute(href))
        }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        val story = page.selectFirst("div.text_story") ?: return ""
        story.select("div.ads_content").remove()
        return story.readableText()
    }

    private fun parseListing(page: Document): List<OnlineBook> =
        page.select("div.read_list-story-item").mapNotNull { row ->
            val thumb = row.selectFirst(".item_thumb") ?: return@mapNotNull null
            val anchor = thumb.selectFirst("a") ?: return@mapNotNull null
            // The menu link carries the full title in an attribute; its own
            // text can be truncated.
            book(
                title = anchor.attr("title").takeIf { it.isNotBlank() } ?: anchor.text(),
                url = anchor.attr("href"),
                coverUrl = thumb.selectFirst("img").imageUrl()
            )
        }
}
