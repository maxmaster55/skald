/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/lnori.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.jsoup.Jsoup

/**
 * Volumes are separate /book/ pages whose chapters anchor into one long
 * document (volume#section-id); the library page carries browse and filter
 * data in card attributes.
 */
class LnoriSource : HtmlSource(
    SiteConfig(id = "lnori", name = "LNORI", baseUrl = "https://lnori.com/")
) {

    private data class Entry(val novel: OnlineBook, val author: String, val tags: List<String>)

    @Volatile
    private var libraryCache: List<Entry>? = null

    override suspend fun fetchPopular(): List<OnlineBook> =
        getLibrary().mapNotNull { it.novel }

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim().lowercase()
        if (term.isEmpty()) return emptyList()
        return getLibrary()
            .filter { entry ->
                entry.novel.title.lowercase().contains(term) ||
                    entry.author.lowercase().contains(term) ||
                    entry.tags.any { it.contains(term) }
            }
            .mapNotNull { it.novel }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)

        // Longest label wins as the volume's display name.
        val volumes = linkedMapOf<String, String>()
        for (anchor in page.select("""a[href^="/book/"]""")) {
            val href = anchor.attr("href")
            if (href.isEmpty()) continue
            val text = anchor.text().replace(Regex("\\s+"), " ").trim()
            val current = volumes[href]
            if (current == null || text.length > current.length) volumes[href] = text
        }

        val chapters = mutableListOf<OnlineChapter>()
        for ((href, label) in volumes.entries.take(MAX_VOLUMES)) {
            val volumeName = volumeName(href, label)
            val volumePage = runCatching {
                Jsoup.parse(fetchString(config.site.trimEnd('/') + href))
            }.getOrNull() ?: continue

            val tocAnchors = volumePage.select("nav.toc-view a[href^=#], nav#toc-list a[href^=#]")
            if (tocAnchors.isNotEmpty()) {
                for (anchor in tocAnchors) {
                    val id = anchor.attr("href").removePrefix("#")
                    if (id.isEmpty()) continue
                    val name = anchor.text().replace(Regex("\\s+"), " ").trim()
                        .ifBlank {
                            volumePage.selectFirst("section#$id")?.selectFirst("h2, h3")?.text()?.trim().orEmpty()
                        }
                        .ifBlank { "Page ${id.filter(Char::isDigit)}" }
                    chapters.add(
                        OnlineChapter(
                            index = chapters.size,
                            title = "$volumeName - $name",
                            url = absolute(href.trimStart('/') + "#" + id)
                        )
                    )
                }
                continue
            }

            for (section in volumePage.select("section[id]")) {
                val heading = section.selectFirst("h2.chapter-title, h2, h3")?.text()
                    ?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                if (heading.isEmpty()) continue
                chapters.add(
                    OnlineChapter(
                        index = chapters.size,
                        title = "$volumeName - $heading",
                        url = absolute(href.trimStart('/') + "#" + section.attr("id"))
                    )
                )
            }
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String {
        val anchor = url.substringAfter('#', "")
        val pagePath = url.substringBefore('#').removePrefix(config.site).trimStart('/')
        if (pagePath.isEmpty()) return ""
        val page = runCatching { document(config.site.trimEnd('/') + "/" + pagePath) }.getOrNull() ?: return ""

        var section = if (anchor.isNotEmpty()) page.selectFirst("section#$anchor") else null
        if (section == null) section = page.selectFirst("section.chapter")
        val main = section?.selectFirst(".main") ?: section ?: return ""
        main.select("h2, h3, .chapter-title").remove()
        return main.readableText()
    }

    private fun getLibrary(): List<Entry> {
        libraryCache?.let { return it }
        synchronized(this) {
            libraryCache?.let { return it }
            val entries = document(absolute("library"))
                .select("article.card")
                .mapNotNull { card ->
                    val name = card.attr("data-t").trim()
                    val link = card.selectFirst("a.stretched-link")?.attr("href")?.trim().orEmpty()
                    if (name.isEmpty() || link.isEmpty()) return@mapNotNull null
                    Entry(
                        novel = book(
                            title = name,
                            url = link.trimStart('/'),
                            coverUrl = card.selectFirst(".card-cover img").imageUrl(),
                            author = card.attr("data-a").trim()
                        ) ?: return@mapNotNull null,
                        author = card.attr("data-a").trim().lowercase(),
                        tags = card.attr("data-tags").split(',')
                            .map { it.trim().lowercase() }
                            .filter { it.isNotEmpty() }
                    )
                }
            libraryCache = entries
            return entries
        }
    }

    private fun volumeName(href: String, label: String): String {
        val cleaned = label.replace(Regex("Start Reading", RegexOption.IGNORE_CASE), "").trim()
        if (cleaned.isNotEmpty()) return cleaned
        val slug = href.trimEnd('/').substringAfterLast('/')
        return slug.split('-')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.uppercase() } }
    }

    private companion object {
        const val MAX_VOLUMES = 30
    }
}
