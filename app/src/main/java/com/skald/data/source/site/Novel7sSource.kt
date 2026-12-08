/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/novel7s.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup

/**
 * Novel7s publishes each novel as a WordPress category whose posts are the
 * chapters, so the whole catalog is the WP REST API: listings and searches are
 * category queries, chapter text is a post lookup by slug.
 */
class Novel7sSource(baseUrl: String = "https://novel7s.com/") : HtmlSource(
    SiteConfig(id = "novel7s", name = "Novel7s", baseUrl = baseUrl)
) {
    private val rest get() = "${config.site}/wp-json/wp/v2"

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseCategories(fetchString("$rest/categories?orderby=count&order=desc&per_page=$PAGE_SIZE&page=1&hide_empty=1&_fields=id,name,slug,count,description,link"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        if (query.isBlank()) return emptyList()
        return parseCategories(
            fetchString(
                "$rest/categories?search=${encode(query)}&per_page=$PAGE_SIZE&page=1" +
                    "&hide_empty=1&_fields=id,name,slug,count,description,link"
            )
        )
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val slug = book.remoteId.trimEnd('/').substringAfterLast('/')
        val cats = JSONArray(fetchString("$rest/categories?slug=$slug&_fields=id,name,count"))
        if (cats.length() == 0) return emptyList()

        val chapters = mutableListOf<OnlineChapter>()
        // WP REST caps per_page at 100; page until a short page comes back.
        for (page in 1..MAX_PAGES) {
            val posts = JSONArray(
                fetchString("$rest/posts?categories=${cats.getJSONObject(0).optLong("id")}" +
                    "&orderby=date&order=asc&per_page=100&page=$page&_fields=title,link")
            )
            for (i in 0 until posts.length()) {
                val post = posts.getJSONObject(i)
                // WP REST nests the title as {"rendered": "..."}.
                val titleHtml = post.optJSONObject("title")?.optString("rendered") ?: post.optString("title", "")
                val rawTitle = Jsoup.parse(titleHtml).text().trim()
                if (rawTitle.isBlank()) continue
                val number = CHAPTER_NUMBER.find(rawTitle)?.groupValues?.get(1)
                chapters += OnlineChapter(
                    index = chapters.size,
                    title = number?.let { "Chapter $it" } ?: rawTitle,
                    url = absolute(post.optString("link"))
                )
            }
            if (posts.length() < 100) break
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String {
        val slug = url.trimEnd('/').substringAfterLast('/')
        val posts = JSONArray(fetchString("$rest/posts?slug=$slug&_fields=content"))
        if (posts.length() == 0) return ""
        val body = Jsoup.parseBodyFragment(posts.getJSONObject(0).getJSONObject("content").optString("rendered"))
        // The first bold-only paragraph repeats the chapter title.
        body.selectFirst("p:has(strong)")?.remove()
        return body.body().readableText()
    }

    private fun parseCategories(payload: String): List<OnlineBook> {
        val categories = JSONArray(payload)
        return (0 until categories.length()).mapNotNull { i ->
            val cat = categories.getJSONObject(i)
            book(
                title = cat.optString("name"),
                url = cat.optString("link"),
                coverUrl = COVER_IN_DESC.find(cat.optString("description"))?.groupValues?.get(1)
            )
        }
    }

    private companion object {
        const val PAGE_SIZE = 18
        const val MAX_PAGES = 30
        val COVER_IN_DESC = Regex("""src=["']([^"'>]+)""")
        val CHAPTER_NUMBER = Regex("""Chapter\s+(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
    }
}
