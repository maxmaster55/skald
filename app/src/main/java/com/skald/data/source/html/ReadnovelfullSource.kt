/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'multisrc/readnovelfull/template.ts' (MIT).

package com.skald.data.source.html

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException

/**
 * The NovelFull family of aggregator clones. They share one listing markup and
 * one AJAX chapter archive, but every site moves the pieces around: which path
 * lists latest novels, whether pages are path segments or query parameters,
 * whether the chapter list is embedded (`noAjax`) or behind an XHR endpoint.
 * All of that variety lives in [SiteConfig.options].
 */
class ReadnovelfullSource(config: SiteConfig) : HtmlSource(config) {

    override suspend fun fetchPopular(): List<OnlineBook> {
        val latestPage = config.opt("latestPage").orEmpty()
        val pageUrl = config.opt("novelListing")?.let { listing ->
            val params = buildList {
                add((config.opt("typeParam") ?: "type") to latestPage)
                config.opt("langParam")?.let { key -> config.opt("urlLangCode")?.let { add(key to it) } }
                add((config.opt("pageParam") ?: "page") to "1")
            }
            "${config.site}/$listing?" + params.joinToString("&") { "${encode(it.first)}=${encode(it.second)}" }
        } ?: when {
            config.flag("pageAsPath") -> "${config.site}/$latestPage"
            else -> "${config.site}/$latestPage?${config.opt("pageParam") ?: "page"}=1"
        }
        return parseNovels(document(pageUrl))
    }

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val searchPage = config.opt("searchPage").orEmpty()
        val searchKey = config.opt("searchKey") ?: "keyword"
        val postSearch = config.flag("postSearch")
        val params = buildList {
            add(searchKey to query)
            config.opt("langParam")?.let { key -> config.opt("urlLangCode")?.let { add(key to it) } }
            if (!postSearch) add((config.opt("pageParam") ?: "page") to "1")
        }
        val encoded = params.joinToString("&") { "${encode(it.first)}=${encode(it.second)}" }
        val url = "${config.site}/$searchPage" + (if (!postSearch) "?$encoded" else "")
        val body = if (postSearch) {
            fetchString(url, referer = "${config.site}/", postBody = encoded)
        } else {
            fetchString(url)
        }
        // Some of these sites answer bot traffic with alert('…') instead of a page.
        ALERT.find(body)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
            ?.let { throw IOException("[$config.name] $it") }
        return parseNovels(Jsoup.parse(body, url))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        var novelId: String? = null
        var totalChapters: Int? = null

        if (!config.flag("noAjax")) {
            novelId = page.selectFirst("#rating")?.attr("data-novel-id")?.takeIf { it.isNotBlank() }
        }
        page.selectFirst("#indexListPage")?.let { holder ->
            holder.attr("data-novel-id").takeIf { it.isNotBlank() }?.let { novelId = it }
            totalChapters = holder.attr("data-total-chapters").toIntOrNull()
        }
        novelId = page.selectFirst("a.set-case")?.attr("data-articleid")?.takeIf { it.isNotBlank() }
            ?: novelId
        for (script in page.select("script")) {
            val code = script.data()
            CHAPTER_PAGINATION.find(code)?.groupValues?.get(1)?.toIntOrNull()?.let { totalChapters = it }
            SOURCE_ID.find(code)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let { novelId = it }
        }

        // Embedded lists are the last line of defence: the `noAjax` sites keep
        // shrinking them to the first page of chapters, and the archive
        // endpoints behind the others have started answering 4xx/empty.
        val inline = if (config.flag("noAjax")) {
            page.selectFirst("ul#idData")?.let(::parseChapterLinks).orEmpty()
        } else emptyList()
        if (inline.isNotEmpty() && totalChapters == null) return inline
        val id = novelId ?: return emptyList()

        val listing = config.opt("chapterListing") ?: "ajax/chapter-archive"
        val paramKey = config.opt("chapterParam") ?: "novelId"
        val endpoint = "${config.site}/$listing"
        val acode = page.selectFirst("span[class*=disqus]")?.attr("data-disqus-identifier")
            ?.takeIf { it.isNotBlank() }
            ?: book.url.trimEnd('/').substringAfterLast('/')
        val body = if (totalChapters != null && totalChapters > 0) {
            runCatching {
                fetchString(
                    endpoint,
                    referer = book.url,
                    postBody = listOf(
                        paramKey to id,
                        "acode" to acode,
                        "cid" to (0 until totalChapters!!).random().toString()
                    ).joinToString("&") { "${encode(it.first)}=${encode(it.second)}" }
                )
            }.getOrNull()
        } else {
            runCatching {
                fetchString("$endpoint?${encode(paramKey)}=${encode(id)}", referer = book.url)
            }.getOrNull()
        } ?: return inline
        // The archive answers either raw HTML or JSON wrapping it in an "html" field.
        val html = runCatching {
            Json.parseToJsonElement(body).jsonObject["html"]?.jsonPrimitive?.content
        }.getOrNull() ?: body
        // Sites like Lib Read keep the widget page but have emptied their
        // archive endpoint; a partial embedded list still beats nothing.
        return parseChapterLinks(Jsoup.parse(html, endpoint)).ifEmpty { inline }
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        val content = CONTENT_SELECTORS.firstNotNullOfOrNull { page.selectFirst(it) } ?: return ""
        content.select("sub, iframe, [class*=unlock-buttons], [class*=ads]").remove()
        return content.readableText()
    }

    /**
     * Listing grids are flat streams of cover images followed by the h3 link
     * naming the novel; pairing them in document order mirrors the streaming
     * parser upstream. Containers can nest, hence the de-duplication.
     */
    private fun parseNovels(page: Document): List<OnlineBook> {
        val novels = LinkedHashMap<String, OnlineBook>()
        for (container in page.select("[class*=archive], .col-content")) {
            var cover: String? = null
            for (element in container.select("img, h3 > a")) {
                when (element.tagName()) {
                    "img" -> cover = element.imageUrl()
                    else -> {
                        val link = element.attr("href")
                        val title = element.attr("title").ifBlank { element.text() }
                        if (link.isNotBlank() && title.isNotBlank()) {
                            book(title, link, coverUrl = cover)?.let { novels.putIfAbsent(it.url, it) }
                        }
                        cover = null
                    }
                }
            }
        }
        return novels.values.toList()
    }

    /** Both the embedded list and the archive answer with anchors or `<option>`s. */
    private fun parseChapterLinks(scope: Element): List<OnlineChapter> =
        scope.select("a[href], option[value]").mapNotNull { element ->
            val href = when (element.tagName()) {
                "a" -> element.attr("href")
                else -> element.attr("value")
            }.trim()
            if (href.isEmpty() || href == "#") return@mapNotNull null
            val title = element.attr("title").ifBlank { element.text() }.trim()
                .ifBlank { return@mapNotNull null }
            OnlineChapter(index = 0, title = title, url = absolute(href))
        }.mapIndexed { index, chapter -> chapter.copy(index = index) }

    private companion object {
        val CONTENT_SELECTORS = listOf("div.txt", "#chr-content", "#chapter-content")
        val ALERT = Regex("""alert\((.*?)\)""")
        val CHAPTER_PAGINATION = Regex("""totalChapters:\s*(\d+)""")
        val SOURCE_ID = Regex("""sourceid=(\d+)""")
    }
}
