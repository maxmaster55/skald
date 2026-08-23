/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/novelrest.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.json.JSONObject
import org.jsoup.Jsoup

/**
 * NovelRest ships a dedicated JSON API for readers under /api/lnreader;
 * everything here is plain request/parse with no scraping.
 */
class NovelRestSource : HtmlSource(
    SiteConfig(id = "novelrest", name = "NovelRest", baseUrl = "https://novelrest.vercel.app/")
) {
    private val api get() = "${config.site}/api/lnreader"

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseNovelList(fetchString("$api/novels?page=1&limit=20&sort=popular"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        if (query.isBlank()) return emptyList()
        return parseNovelList(fetchString("$api/novels?q=${encode(query)}&page=1&limit=20"))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val slug = book.remoteId.removePrefix("/novels/").trim('/')
        if (slug.isEmpty()) return emptyList()
        val data = runCatching { JSONObject(fetchString("$api/novels/$slug")) }.getOrNull()
            ?: return emptyList()
        val chapters = data.optJSONArray("chapters") ?: return emptyList()
        return (0 until chapters.length()).mapNotNull { i ->
            val chapter = chapters.getJSONObject(i)
            val number = chapter.optString("number")
            if (number.isEmpty()) return@mapNotNull null
            OnlineChapter(
                index = i,
                title = chapter.optString("title").ifBlank { "Chapter $number" },
                url = absolute("/novels/$slug/$number")
            )
        }
    }

    /** Chapter URLs are /novels/{slug}/{number}; the API wants /api/novels/{slug}/chapters/{number}. */
    override suspend fun fetchChapterText(url: String): String {
        val rest = url.substringAfter("/novels/", "")
        val slug = rest.substringBefore('/')
        val number = rest.substringAfter('/', "").substringBefore('?')
        if (slug.isEmpty() || number.isEmpty() || number == rest) return ""

        val payload = runCatching {
            JSONObject(fetchString("$api/novels/$slug/chapters/$number"))
        }.getOrNull() ?: return ""
        val html = payload.optString("contentHtml")
        if (html.isBlank()) return ""
        return Jsoup.parseBodyFragment(html).body().readableText()
    }

    private fun parseNovelList(payload: String): List<OnlineBook> = runCatching {
        val novels = JSONObject(payload).optJSONArray("novels") ?: return emptyList()
        (0 until novels.length()).mapNotNull { i ->
            val novel = novels.getJSONObject(i)
            book(
                title = novel.optString("title"),
                url = "/novels/${novel.optString("slug")}",
                coverUrl = novel.optString("coverImage").takeIf { it.isNotBlank() }
            )
        }
    }.getOrDefault(emptyList())
}
