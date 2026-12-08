/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/mynovels.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import org.jsoup.Jsoup

/**
 * Django catalogue whose chapter lists and bodies are CSRF-gated AJAX
 * endpoints returning JSON envelopes with HTML fragments inside.
 */
class MynovelsSource(baseUrl: String = "https://mynovels.su/") : HtmlSource(
    SiteConfig(id = "mynovels", name = "Mynovels", baseUrl = baseUrl)
) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document("${config.site}/catalog/?ordering=popularity"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return parseListing(document("${config.site}/catalog/?search=${encode(term)}"))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val raw = fetchString(book.url)
        val csrf = CSRF_PATTERN.find(raw)?.groupValues?.get(1).orEmpty()
        val bookId = BOOK_ID_PATTERN.find(raw)?.groupValues?.get(1).orEmpty()
        if (csrf.isEmpty() || bookId.isEmpty()) return emptyList()

        // Each pagination option covers a numeric chapter range; walk them all.
        val pages = Jsoup.parse(raw)
            .select("#select-pagination-chapter > option")
            .mapNotNull { it.attr("value").trim().toIntOrNull() }
            .ifEmpty { listOf(1) }

        val chapters = mutableListOf<OnlineChapter>()
        for (sitePage in pages.take(MAX_SITE_PAGES)) {
            val body = try {
                Jsoup.connect(
                    "${config.site}/book/ajax/chapter-pagination" +
                        "?csrfmiddlewaretoken=$csrf&book_id=$bookId&page=$sitePage"
                )
                    .referrer(book.url)
                    .header("X-Requested-With", "XMLHttpRequest")
                    .ignoreContentType(true)
                    .execute()
                    .body()
                    .orEmpty()
            } catch (e: Exception) {
                throw IOException("Mynovels chapter list request failed.", e)
            }
            val html = runCatching {
                json.parseToJsonElement(body).jsonObject.str("html")
            }.getOrDefault("")
            if (html.isBlank()) continue

            for (anchor in Jsoup.parse(html).select("a")) {
                val href = anchor.attr("href").trim().removePrefix("/")
                val title = anchor.selectFirst(".title")?.text()?.trim() ?: continue
                if (href.isEmpty()) continue
                val locked = anchor.selectFirst(".cost")?.text()?.trim()?.isNotEmpty() == true
                chapters.add(
                    OnlineChapter(
                        index = chapters.size,
                        title = if (locked) "🔒 $title" else title,
                        url = absolute(href)
                    )
                )
            }
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String {
        val raw = fetchString(url)
        val csrf = CSRF_PATTERN.find(raw)?.groupValues?.get(1).orEmpty()
        val chapterId = CHAPTER_ID_PATTERN.find(raw)?.groupValues?.get(1).orEmpty()
        if (csrf.isEmpty() || chapterId.isEmpty()) return ""

        val body = try {
            Jsoup.connect("${config.site}/book/ajax/read-chapter/$chapterId")
                .referrer(url)
                .header("Cookie", "csrftoken=$csrf")
                .header("X-Requested-With", "XMLHttpRequest")
                .ignoreContentType(true)
                .execute()
                .body()
                .orEmpty()
        } catch (e: Exception) {
            throw IOException("Mynovels chapter request failed.", e)
        }

        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return ""
        val content = root.str("content")
        if (content.isBlank()) return ""
        return Jsoup.parse(content).body().readableText()
    }

    private fun parseListing(page: org.jsoup.nodes.Document): List<OnlineBook> =
        page.select("a.item").mapNotNull { element ->
            val href = element.attr("href").trim()
            if (href.isEmpty()) return@mapNotNull null
            book(
                title = element.selectFirst("div.title")?.text()?.trim().orEmpty(),
                url = href.removePrefix("/"),
                coverUrl = element.selectFirst("img").imageUrl()
            )
        }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private companion object {
        const val MAX_SITE_PAGES = 20
        val CSRF_PATTERN = Regex("""window\.CSRF_TOKEN = "([^"]+)"""")
        val BOOK_ID_PATTERN = Regex("""const OBJECT_BY_COMMENT = (\d+)""")
        val CHAPTER_ID_PATTERN = Regex("""const CHAPTER_ID = "(\d+)""")
    }
}
