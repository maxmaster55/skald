/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'multisrc/novelfire/template.ts' (MIT).

package com.skald.data.source.html

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * NovelFire / NovelPhoenix: a Laravel front end whose chapter lists live in a
 * DataTables JSON endpoint rather than in the novel page, so chapters are one
 * AJAX call with the site's fixed column boilerplate. Chapter bodies hide
 * their text inside custom `nf-…` obfuscation tags that get pruned first.
 */
class NovelfireSource(config: SiteConfig) : HtmlSource(config) {

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseNovels(document("${config.site}/search-adv?$POPULAR_PARAMS&page=1"), ".novel-item")

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseNovels(
            document("${config.site}/search?keyword=${encode(query)}&page=1"),
            ".novel-list.chapters .novel-item"
        )

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        val postId = page.selectFirst("#novel-report")?.attr("report-post_id")
            ?.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
        postId?.let { id ->
            runCatching { fetchAllChapters(book.url, id) }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?.let { return it }
        }
        // Fallback when the AJAX endpoint refuses us: the paginated widget page.
        val widgetPath = book.url.removePrefix(config.site)
        return document(absolute("$widgetPath/chapters"))
            .select(".chapter-list li")
            .mapNotNull { row ->
                val link = row.selectFirst("a[href]") ?: return@mapNotNull null
                val title = link.attr("title").ifBlank { link.text() }.trim()
                if (title.isEmpty()) return@mapNotNull null
                absolute(link.attr("href")) to title
            }
            .mapIndexed { index, (url, title) -> OnlineChapter(index = index, title = title, url = url) }
    }

    override suspend fun fetchChapterText(url: String): String {
        val content = document(url).selectFirst("#content") ?: return ""
        // Custom `nf-*` tags carry anti-scrape noise; everything else is prose.
        content.select("*")
            .filter { element -> element.tagName().length > 5 && element.tagName().startsWith("nf") }
            .forEach { it.remove() }
        return content.readableText()
    }

    /** The whole list arrives in one DataTables reply; `n_sort` gives the order. */
    private fun fetchAllChapters(novelUrl: String, postId: String): List<OnlineChapter> {
        val novelPath = novelUrl.removePrefix(config.site)
        val params = linkedMapOf(
            "draw" to "1",
            "columns[0][data]" to "n_sort",
            "columns[0][name]" to "cmm_posts_detail.n_sort",
            "columns[0][searchable]" to "true",
            "columns[0][orderable]" to "true",
            "columns[0][search][value]" to "",
            "columns[0][search][regex]" to "false",
            "columns[1][data]" to "bookmark_created_at",
            "columns[1][name]" to "bookmark_chapters.created_at",
            "columns[1][searchable]" to "false",
            "columns[1][orderable]" to "true",
            "columns[1][search][value]" to "",
            "columns[1][search][regex]" to "false",
            "order[0][column]" to "0",
            "order[0][dir]" to "asc",
            "order[0][name]" to "cmm_posts_detail.n_sort",
            "start" to "0",
            "length" to "-1",
            "search[value]" to "",
            "search[regex]" to "false",
            "post_id" to postId,
            "only_bookmark" to "false",
            "_" to System.currentTimeMillis().toString()
        )
        val query = params.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
        val data = Json.parseToJsonElement(fetchString("${config.site}/ajax/listChapterDataAjax?$query"))
            .jsonObject["data"]?.jsonArray ?: return emptyList()

        return data.mapNotNull { entry ->
            val chapter = entry as? JsonObject ?: return@mapNotNull null
            val number = chapter.textOf("n_sort")?.toIntOrNull() ?: return@mapNotNull null
            val title = Jsoup.parse(chapter.textOf("title") ?: chapter.textOf("slug") ?: return@mapNotNull null)
                .text()
                .replace(ZERO_WIDTH, "")
                .trim()
            if (title.isEmpty()) return@mapNotNull null
            absolute("$novelPath/chapter-$number") to title
        }
            // The endpoint already answers sorted by `n_sort` ascending.
            .mapIndexed { index, (url, title) -> OnlineChapter(index = index, title = title, url = url) }
    }

    private fun parseNovels(page: Document, itemSelector: String): List<OnlineBook> =
        page.select(itemSelector).mapNotNull { item ->
            val link = item.selectFirst("> a[href]") ?: item.selectFirst("h4 a[href]")
                ?: return@mapNotNull null
            book(
                title = link.attr("title").ifBlank { item.selectFirst("h4")?.text().orEmpty() },
                url = link.attr("href"),
                coverUrl = item.selectFirst(".novel-cover > img").imageUrl()
            )
        }

    private fun JsonObject.textOf(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !== JsonNull }?.content

    private companion object {
        val POPULAR_PARAMS =
            "ctgcon=and&totalchapter=0&ratcon=min&rating=0&status=-1&sort=rank-top&tagcon=and"
        val ZERO_WIDTH = Regex("[\\u200B-\\u200D\\uFEFF]")
    }
}
