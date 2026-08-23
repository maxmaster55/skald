/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/novelhi.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.json.JSONObject
import org.jsoup.Jsoup

/**
 * NovelHi drives everything through two JSON endpoints: a paged shelf search
 * for listings, and a per-book chapter index. Chapter bodies come back as a
 * JSON blob whose text is ROT13'd around the HTML tags.
 */
class NovelHiSource : HtmlSource(
    SiteConfig(id = "novelhi", name = "NovelHi", baseUrl = "https://novelhi.com/")
) {
    private fun shelf(keyword: String?): List<OnlineBook> {
        val params = StringBuilder("curr=1&limit=10")
        if (!keyword.isNullOrBlank()) params.append("&keyword=").append(encode(keyword))
        val list = JSONObject(fetchString("${config.site}/book/searchByPageInShelf?$params"))
            .optJSONObject("data")?.optJSONArray("list")
            ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val item = list.getJSONObject(i)
            book(
                title = item.optString("bookName"),
                url = "/s/${item.optString("simpleName")}",
                coverUrl = item.optString("picUrl").takeIf { it.isNotBlank() },
                author = item.optString("authorName")
            )
        }
    }

    override suspend fun fetchPopular(): List<OnlineBook> = shelf(null)

    override suspend fun fetchSearch(query: String): List<OnlineBook> = shelf(query)

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        val bookId = page.selectFirst("#bookId")?.attr("value") ?: return emptyList()

        val list = JSONObject(
            fetchString("${config.site}/book/queryIndexList?bookId=$bookId&curr=1&limit=$INDEX_LIMIT")
        ).optJSONObject("data")?.optJSONArray("list") ?: return emptyList()

        return (0 until list.length()).mapNotNull { i ->
            val entry = list.getJSONObject(i)
            val number = entry.optString("indexNum")
            val name = entry.optString("indexName").ifBlank { "Chapter" }
            if (number.isEmpty()) return@mapNotNull null
            OnlineChapter(index = i, title = name, url = absolute("${book.remoteId}/$number"))
        }.asReversed().mapIndexed { index, chapter -> chapter.copy(index = index) }
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        val contentPath = page.selectFirst("#chapterContentPath")?.attr("value") ?: return ""
        val token = page.selectFirst("#chapterContentToken")?.attr("value") ?: return ""

        val payload = JSONObject(
            fetchString(
                absolute(contentPath) + "?token=$token",
                referer = url
            )
        )
        val raw = payload.optJSONObject("data")?.optString("content") ?: return ""

        // Undo the ROT13 that scrambles letters while leaving markup alone.
        val html = rot13AroundTags(raw)
            .replace(Regex("<sent\\b", RegexOption.IGNORE_CASE), "<p")
            .replace("</sent>", "</p>")
            .replace(Regex("<br\\s*/?>"), "")
        return Jsoup.parseBodyFragment(html).body().readableText()
    }

    private fun rot13AroundTags(html: String): String {
        val out = StringBuilder(html.length)
        var inTag = false
        for (ch in html) {
            when {
                ch == '<' -> { inTag = true; out.append(ch) }
                ch == '>' -> { inTag = false; out.append(ch) }
                inTag -> out.append(ch)
                ch in 'a'..'z' -> out.append('a' + (ch - 'a' + 13) % 26)
                ch in 'A'..'Z' -> out.append('A' + (ch - 'A' + 13) % 26)
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    private companion object {
        /** Deliberately absurd limit — one call must return the whole index. */
        const val INDEX_LIMIT = 42121
    }
}
