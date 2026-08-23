/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/novelbuddy.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.json.JSONObject
import org.jsoup.Jsoup

/**
 * NovelBuddy is a Next.js app: listings come from its JSON search API, novel
 * and chapter data from the `__NEXT_DATA__` blob embedded in every page, with
 * a dedicated chapters API keyed by the numeric title id.
 */
class NovelBuddySource : HtmlSource(
    SiteConfig(id = "novelbuddy", name = "NovelBuddy", baseUrl = "https://novelbuddy.me/")
) {
    private val api get() = "https://api.${config.site.removePrefix("https://")}"

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseItems(fetchString("$api/titles/search?sort=views&page=1&limit=24"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseItems(fetchString("$api/titles/search?q=${encode(query)}&page=1&limit=24"))

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = fetchString(book.url)
        val manga = nextData(page)?.optJSONObject("props")
            ?.optJSONObject("pageProps")
            ?.optJSONObject("initialManga")
            ?: return emptyList()

        val mangaId = manga.optString("id")
        val contentVersion = manga.optInt("content_version", manga.optInt("cv", -1))

        val chapters = runCatching {
            val suffix = if (contentVersion > 0) "?cv=$contentVersion" else ""
            val json = JSONObject(fetchString("$api/titles/$mangaId/chapters$suffix"))
            if (!json.optBoolean("success")) throw IllegalStateException("Chapters API refused.")
            json.optJSONObject("data")?.optJSONArray("chapters")
                ?: throw IllegalStateException("No chapters payload.")
        }.getOrElse {
            manga.optJSONArray("chapters") ?: return emptyList()
        }

        return (chapters.length() - 1 downTo 0).mapNotNull { i ->
            val chapter = chapters.getJSONObject(i)
            val href = chapter.optString("url").removePrefix("/")
            val name = chapter.optString("name").ifBlank { "Chapter" }
            // The reader API needs both ids; carry them in the query string.
            val chapterId = chapter.optString("id")
            val path = if (mangaId.isNotEmpty() && chapterId.isNotEmpty()) {
                "$href?id=$mangaId&chapterId=$chapterId"
            } else href
            if (path.isEmpty() || path == "?id=&chapterId=") return@mapNotNull null
            OnlineChapter(index = 0, title = name, url = absolute(path))
        }.mapIndexed { index, chapter -> chapter.copy(index = index) }
    }

    override suspend fun fetchChapterText(url: String): String {
        val novelId = url.substringAfter("id=", "").substringBefore('&')
        val chapterId = url.substringAfter("chapterId=", "")

        var content = ""
        if (novelId.isNotEmpty() && chapterId.isNotEmpty()) {
            content = runCatching {
                JSONObject(fetchString("$api/titles/$novelId/chapters/$chapterId"))
                    .optJSONObject("data")
                    ?.optJSONObject("chapter")
                    ?.optString("content")
                    .orEmpty()
            }.getOrDefault("")
        }
        if (content.isBlank()) {
            val initial = nextData(fetchString(url.substringBefore('?')))
                ?.optJSONObject("props")
                ?.optJSONObject("pageProps")
                ?.optJSONObject("initialChapter")
                ?: return ""
            content = initial.optString("content")
        }
        content = AD_INJECTION.replace(content, "")
        return Jsoup.parseBodyFragment(content).body().readableText()
    }

    /** The `__NEXT_DATA__` script holds the server-rendered page state as JSON. */
    private fun nextData(page: String): JSONObject? = runCatching {
        NEXT_DATA.find(page)?.groupValues?.get(1)?.let { JSONObject(it) }
    }.getOrNull()

    private fun parseItems(payload: String): List<OnlineBook> = runCatching {
        val items = JSONObject(payload).optJSONObject("data")?.optJSONArray("items")
            ?: return emptyList()
        (0 until items.length()).mapNotNull { i ->
            val item = items.getJSONObject(i)
            book(
                title = item.optString("name"),
                url = "/" + item.optString("url").removePrefix("/"),
                coverUrl = item.optString("cover").takeIf { it.isNotBlank() }
            )
        }
    }.getOrDefault(emptyList())

    private companion object {
        val NEXT_DATA = Regex(
            """<script id="__NEXT_DATA__" type="application/json">(.*?)</script>""",
            RegexOption.DOT_MATCHES_ALL
        )
        val AD_INJECTION = Regex(
            """Find authorized novels in Webnovel.*?faster updates, better experience.*?""" +
                """Please click www\.webnovel\.com for visiting\.""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
    }
}
