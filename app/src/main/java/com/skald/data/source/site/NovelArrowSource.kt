/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/novelarrow.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * Novel Arrow renders its listings server-side but serves chapters from a JSON
 * API under `api-web/`; when that API hiccups the chapter list can still be
 * recovered with a regex over the novel page's streamed JSON.
 */
class NovelArrowSource : HtmlSource(
    SiteConfig(id = "novelarrow", name = "Novel Arrow", baseUrl = "https://novelarrow.com/")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document(absolute("novels/latest?page=1")))

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseListing(document("${config.site}/novels/search?keyword=${encode(query)}&page=1"))

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val novelId = book.remoteId.trimEnd('/').substringAfterLast('/')
        return runCatching {
            apiChapters(novelId)
        }.getOrElse {
            // Fallback: scrape the raw chapter ids/names out of the page stream.
            val page = fetchString(book.url)
            val found = LinkedHashMap<String, String>()
            CHAPTER_STREAM.findAll(page).forEach { match ->
                found.putIfAbsent("chapter/$novelId/${match.groupValues[1]}", match.groupValues[2])
            }
            found.entries.mapIndexedTo(mutableListOf()) { index, (path, name) ->
                OnlineChapter(index = index, title = name, url = absolute(path))
            }
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val parts = url.substringAfter("/chapter/").split('/')
        if (parts.size < 2) return ""
        val body = runCatching {
            val json = JSONObject(
                fetchString("${config.site}/api-web/novels/${parts[0]}/chapters/${parts[1]}")
            )
            json.optJSONObject("item")
                ?.optJSONObject("chapterInfo")
                ?.optString("chapter_content")
                .orEmpty()
        }.getOrDefault("")
        if (body.isNotBlank()) return Jsoup.parseBodyFragment(body).body().readableText()
        return document(url).selectFirst(".site-reading-copy").readableText()
    }

    private fun apiChapters(novelId: String): MutableList<OnlineChapter> {
        val items = JSONObject(
            fetchString("${config.site}/api-web/novels/$novelId/chapters?sort=asc")
        ).optJSONArray("items") ?: throw IllegalStateException("No items in chapter API.")
        val chapters = mutableListOf<OnlineChapter>()
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val id = item.optString("chapter_id")
            val name = item.optString("chapter_name").ifBlank { "Chapter" }
            if (id.isEmpty()) continue
            chapters += OnlineChapter(index = chapters.size, title = name, url = absolute("chapter/$novelId/$id"))
        }
        if (chapters.isEmpty()) throw IllegalStateException("Chapter API returned nothing.")
        return chapters
    }

    private fun parseListing(page: Document): List<OnlineBook> =
        page.select("article").mapNotNull { element ->
            book(
                title = element.selectFirst("h2")?.text().orEmpty(),
                url = element.selectFirst("a")?.attr("href").orEmpty(),
                coverUrl = element.selectFirst("img").imageUrl()
            )
        }

    private companion object {
        // Tolerates both plain and backslash-escaped JSON in the streamed payload.
        val CHAPTER_STREAM = Regex("""\\?"chapter_id\\?":\\?"([^"]+)\\?",\\?"chapter_name\\?":\\?"([^"]+)\\?"""")
    }
}
