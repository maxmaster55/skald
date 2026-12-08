/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.source

import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/**
 * A site described instead of programmed: which URLs to hit and which CSS
 * selectors hold the title, the link, the cover, the chapter rows and the
 * chapter body.
 *
 * The overwhelming majority of novel sites are exactly this — a listing page
 * and a content page — so they need no code of their own, only a row of data.
 * A site that needs real logic (a JSON API, an AJAX chapter endpoint, an
 * encoded body) subclasses [HtmlSource] directly instead.
 *
 * Paths may contain `{query}` (url-encoded search term) and `{page}` (1-based
 * page number). Selectors named `list*` and `chapter*` are resolved *within*
 * their row element; everything else is resolved against the document.
 */
data class ParserSpec(
    /** Listing page of popular/featured novels. */
    val popularPath: String,
    /** Search results page; must contain `{query}`. */
    val searchPath: String,
    /** One result card in a listing page. */
    val listItem: String,
    val listTitle: String = "a",
    val listLink: String = "a",
    val listCover: String = "img",
    /** One chapter row on the novel page (or on [chapterListPath]). */
    val chapterItem: String,
    val chapterTitle: String = "a",
    val chapterLink: String = "a",
    /** Chapter body containers, tried in order until one has text. */
    val content: List<String>,
    /** Sites that list newest chapter first need the order flipped. */
    val reverseChapters: Boolean = false,
    /**
     * Separate page holding the chapter list, relative to the novel URL
     * (e.g. `"/chapters"`). Null means the novel page carries them itself.
     */
    val chapterListPath: String? = null,
    /** Selector for the author on a novel page, when the listing omits it. */
    val listAuthor: String? = null
)

/** A site whose whole behaviour is its [ParserSpec]. */
open class SpecSource(
    config: SiteConfig,
    private val spec: ParserSpec
) : HtmlSource(config) {

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseListing(document(url(spec.popularPath, "")))

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseListing(document(url(spec.searchPath, query)))

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(spec.chapterListPath?.let { book.url.trimEnd('/') + it } ?: book.url)
        val rows = page.select(spec.chapterItem).mapNotNull { row ->
            val href = row.href(spec.chapterLink) ?: return@mapNotNull null
            val title = row.textOf(spec.chapterTitle).ifBlank { "Chapter" }
            absolute(href) to title
        }
        val ordered = if (spec.reverseChapters) rows.asReversed() else rows
        return ordered.mapIndexed { index, (url, title) ->
            OnlineChapter(index = index, title = title, url = url)
        }
    }

    override suspend fun chapterContent(
        book: com.skald.domain.model.source.OnlineBook,
        chapter: com.skald.domain.model.source.OnlineChapter
    ): Result<String> = runCatching {
        // Callers may sit on Main (catalog sheet); the fetch below is blocking IO.
        withContext(Dispatchers.IO) {
            val url = chapter.url ?: error("Chapter ${chapter.index} has no address")
            fetchChapterText(url).ifBlank { error("Chapter page was empty") }
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        return spec.content.firstNotNullOfOrNull { selector ->
            page.selectFirst(selector).readableText().takeIf { it.isNotBlank() }
        } ?: ""
    }

    private fun parseListing(page: Document): List<OnlineBook> =
        page.select(spec.listItem).mapNotNull { row ->
            book(
                title = row.textOf(spec.listTitle),
                url = row.href(spec.listLink) ?: return@mapNotNull null,
                coverUrl = row.selectFirst(spec.listCover).imageUrl(),
                author = spec.listAuthor?.let { row.textOf(it) }.orEmpty()
            )
        }

    private fun url(path: String, query: String): String =
        absolute(path.replace("{query}", encode(query)).replace("{page}", "1"))

    /** Text of a selector inside this row; the row's own text when it matches nothing. */
    private fun Element.textOf(selector: String): String =
        (selectFirst(selector) ?: this).text().trim()

    private fun Element.href(selector: String): String? =
        (selectFirst(selector) ?: this).attr("href").trim().takeIf { it.isNotEmpty() }
}
