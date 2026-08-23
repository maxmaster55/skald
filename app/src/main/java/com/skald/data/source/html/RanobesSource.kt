/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'multisrc/ranobes/template.ts' (MIT).

package com.skald.data.source.html

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.jsoup.nodes.Document

/**
 * Ranobes (English ranobes.top, Russian ranobes.com), a DLE-based catalog.
 * The novel page only carries the newest handful of chapters; the full list
 * lives on a `/chapters/…/page/N` listing that has to be walked page by page.
 */
class RanobesSource(config: SiteConfig) : HtmlSource(config) {

    private val isRussian get() = config.id == "ranobes-ru"
    private val sectionPath: String get() = config.opt("path") ?: if (isRussian) "ranobe" else "novels"

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseShorts(fetch("${config.site}/$sectionPath/page/1/"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        if (isRussian) {
            parseShorts(
                post(
                    "${config.site}/index.php?do=search",
                    mapOf(
                        "do" to "search",
                        "subaction" to "search",
                        "search_start" to "1",
                        "story" to query
                    ),
                    referer = "${config.site}/"
                )
            )
        } else {
            parseShorts(fetch("${config.site}/search/${encode(query)}/page/1"))
        }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val slug = chapterSlug(book.url)
        val collected = ArrayList<Pair<String, String>>()
        var seenFirst: String? = null
        for (page in 1..MAX_PAGES) {
            val listing = runCatching {
                fetch("${config.site}/chapters/$slug/page/$page")
            }.getOrNull() ?: break
            val entries = dataJson(listing)?.let { jsonEntries(it) } ?: anchorEntries(listing)
            if (entries.isEmpty()) break
            // The site redirects bare page numbers to a canonical URL; a repeated
            // first entry means we are being bounced back to the same listing.
            val firstHref = entries.first().second
            if (firstHref == seenFirst) break
            if (seenFirst == null) seenFirst = firstHref
            collected += entries
            if (entries.size < CHAPTERS_PER_PAGE) break
        }
        return collected.asReversed()
            .mapIndexed { index, (url, title) -> OnlineChapter(index = index, title = title, url = url) }
    }

    override suspend fun fetchChapterText(url: String): String =
        fetch(url).selectFirst("div.text#arrticle").readableText()

    /** Listing cards carry the title/link in an `h2.title` and the cover in a `figure[style]`. */
    private fun parseShorts(page: Document): List<OnlineBook> =
        page.select(".short-cont").mapNotNull { element ->
            val link = element.selectFirst("h2.title a") ?: return@mapNotNull null
            val href = link.attr("href").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val style = element.selectFirst("figure[style]")?.attr("style").orEmpty()
            book(
                title = link.text(),
                url = href,
                coverUrl = COVER_IN_STYLE.find(style)?.groupValues?.get(1)
            )
        }

    /**
     * The English site keys its chapter listings by numeric id
     * (`/novels/91348-title.html` → `/chapters/91348`), the Russian one by the
     * name slug (`/ranobe/635066-name.html` → `/chapters/name`).
     */
    private fun chapterSlug(novelUrl: String): String {
        val tail = novelUrl
            .substringAfter("${config.site}/", "")
            .removePrefix("$sectionPath/")
            .removeSuffix(".html")
        val slug = if (isRussian) tail.substringAfter('-') else tail.substringBefore('-')
        return encode(slug)
    }

    private fun anchorEntries(page: Document): List<Pair<String, String>> =
        page.select(".cat_block.cat_line > a[title]").mapNotNull { link ->
            val href = link.attr("href").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            absolute(href) to link.attr("title").trim().ifBlank { "Chapter" }
        }

    /** Newer deployments embed the whole page of chapters as JSON in a script tag. */
    private fun jsonEntries(root: JsonObject): List<Pair<String, String>>? {
        val chapters = root["chapters"]?.jsonArray ?: return null
        return chapters.mapNotNull { item ->
            val entry = item.jsonObject
            val link = entry.string("link") ?: return@mapNotNull null
            absolute(link) to (entry.string("title")?.ifBlank { null } ?: "Chapter")
        }
    }

    private fun dataJson(page: Document): JsonObject? = runCatching {
        val script = page.select("script").firstOrNull { it.data().contains(DATA_MARKER) } ?: return null
        val payload = script.data().substringAfter(DATA_MARKER).substringBefore(";</script>")
        json.parseToJsonElement(payload).jsonObject
    }.getOrNull()

    /**
     * Chapter pages are reached through raw HTML here because the text sits in
     * `<div class="text" id="arrticle">`; everything else goes through [fetch],
     * which also screens for the site's bot-check interstitial.
     */
    private suspend fun fetch(target: String): Document {
        val page = document(target)
        val title = page.title().trim()
        if (title in BOT_TITLES) throw IOException("[$config.name] bot check, cannot fetch [$target].")
        return page
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private companion object {
        val json = Json
        const val DATA_MARKER = "window.__DATA__ ="
        const val MAX_PAGES = 100
        const val CHAPTERS_PER_PAGE = 25
        val COVER_IN_STYLE = Regex("""url\(["']?(.*?)["']?\)""")
        val BOT_TITLES = setOf(
            "Bot Verification",
            "You are being redirected...",
            "Un instant...",
            "Just a moment...",
            "Redirecting..."
        )
    }
}
