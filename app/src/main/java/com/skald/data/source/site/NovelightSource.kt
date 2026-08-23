/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/novelight.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * Novelight is a Django app: the chapter list and chapter bodies live behind
 * AJAX views that want the page's CSRF token (and, for reading, the token as a
 * cookie), so those two calls bypass the plain fetch helper.
 */
class NovelightSource : HtmlSource(
    SiteConfig(id = "novelight", name = "Novelight", baseUrl = "https://novelight.net/")
) {
    override suspend fun fetchPopular(): List<OnlineBook> =
        parseCatalog(document("${config.site}/catalog/?&ordering=popularity&page=1"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseCatalog(document("${config.site}/catalog/?search=${encode(query)}"))

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val raw = fetchString(book.url)
        val csrf = CSRF_TOKEN.find(raw)?.groupValues?.get(1)
        val bookId = BOOK_ID.find(raw)?.groupValues?.get(1) ?: return emptyList()
        val totalPages = OPTION_PAGE.findAll(raw).lastOrNull()?.groupValues?.get(1)?.toIntOrNull() ?: 1

        // The endpoint numbers pages from the back; walking 1..N in client order
        // therefore visits server pages N..1, i.e. oldest chapters first.
        val chapters = mutableListOf<OnlineChapter>()
        for (clientPage in 1..totalPages.coerceAtMost(MAX_PAGES)) {
            val html = runCatching {
                ajax(
                    "${config.site}/book/ajax/chapter-pagination" +
                        "?csrfmiddlewaretoken=$csrf&book_id=$bookId&page=${totalPages - clientPage + 1}",
                    referer = book.url,
                    cookie = null
                )
            }.getOrNull() ?: continue
            val payload = runCatching { JSONObject(html).optString("html") }.getOrDefault("")
            if (payload.isEmpty()) continue

            val rows = Jsoup.parseBodyFragment(payload).select("a")
            val pageChapters = rows.mapIndexedNotNull { i, anchor ->
                val title = anchor.selectFirst(".title")?.text()?.trim()?.ifBlank { null }
                    ?: return@mapIndexedNotNull null
                val href = anchor.attr("href").removePrefix("/")
                if (href.isEmpty()) return@mapIndexedNotNull null
                val locked = anchor.selectFirst(".cost")?.text()?.trim()?.isNotEmpty() == true
                OnlineChapter(index = i, title = if (locked) "🔒 $title" else title, url = absolute(href))
            }
            chapters += pageChapters.asReversed().map { it.copy(index = chapters.size + it.index) }
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String {
        val raw = fetchString(url)
        val csrf = CSRF_TOKEN.find(raw)?.groupValues?.get(1) ?: return ""
        val chapterId = CHAPTER_ID.find(raw)?.groupValues?.get(1) ?: return ""

        val payload = runCatching {
            JSONObject(
                ajax(
                    "${config.site}/book/ajax/read-chapter/$chapterId",
                    referer = url,
                    cookie = "csrftoken=$csrf"
                )
            )
        }.getOrNull() ?: return ""

        val body = Jsoup.parseBodyFragment(payload.optString("content"))
        body.select("script").remove()
        // The view tags its container with a per-chapter class name.
        val container = payload.optString("class")
            .takeIf { it.isNotBlank() }
            ?.let { cls -> body.selectFirst(".$cls") }
            ?: body.body()
        return container.readableText()
    }

    /** GET with the AJAX headers Django expects; [cookie] carries the CSRF token when reading. */
    private fun ajax(url: String, referer: String, cookie: String?): String =
        Jsoup.connect(url)
            .userAgent(BROWSER_UA)
            .referrer(referer)
            .header("X-Requested-With", "XMLHttpRequest")
            .apply { cookie?.let { header("Cookie", it) } }
            .ignoreContentType(true)
            .execute()
            .body()

    private fun parseCatalog(page: Document): List<OnlineBook> =
        page.select("a.item").mapNotNull { element ->
            book(
                title = element.selectFirst("div.title")?.text().orEmpty(),
                url = element.attr("href"),
                coverUrl = element.selectFirst("img").imageUrl()
            )
        }

    private companion object {
        const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
        const val MAX_PAGES = 200
        val CSRF_TOKEN = Regex("""window\.CSRF_TOKEN = "([^"]+)"""")
        val BOOK_ID = Regex("""const OBJECT_BY_COMMENT = (\d+)""")
        val CHAPTER_ID = Regex("""const CHAPTER_ID = "(\d+)""")
        val OPTION_PAGE = Regex("""<option value="(\d+)"""")
    }
}
