/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/puffinFolio.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.net.URLDecoder
import org.jsoup.nodes.Element

/**
 * Puffin Folio is a small single-page catalogue: everything lives on /browse,
 * search filters it locally, and covers ride through next/image so the real
 * file sits in their `url=` query parameter.
 */
class PuffinFolioSource : HtmlSource(
    SiteConfig(id = "puffinfolio", name = "Puffin Folio", baseUrl = "https://www.puffinfolio.com/")
) {
    override suspend fun fetchPopular(): List<OnlineBook> = novelList()

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        novelList().filter { it.title.contains(query.trim(), ignoreCase = true) }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        return page.select("li a[href*=\"/chapter/\"]").mapNotNull { link ->
            val href = link.attr("href").removePrefix("/")
            if (href.isEmpty()) return@mapNotNull null
            // Strip the leading chapter-number badge so the label reads plainly.
            val label = link.selectFirst("span")
            val name = sequenceOf(label?.ownText(), link.text())
                .firstOrNull { !it.isNullOrBlank() }
                ?.trim() ?: href.substringAfterLast('/')
            OnlineChapter(
                index = CHAPTER_NUMBER.find(href)?.groupValues?.get(1)?.toIntOrNull() ?: 0,
                title = name,
                url = absolute(href)
            )
        }.sortedBy { it.index }
            .mapIndexed { position, chapter -> chapter.copy(index = position) }
    }

    override suspend fun fetchChapterText(url: String): String =
        document(url).selectFirst(".reader-prose").readableText()

    private fun novelList(): List<OnlineBook> {
        val page = document(absolute("browse"))
        val seen = HashSet<String>()
        return page.select("a[href^=\"/novel/\"]").mapNotNull { link ->
            val href = link.attr("href")
            if (href.contains("/chapter/")) return@mapNotNull null
            val path = href.removePrefix("/")
            if (!seen.add(path)) return@mapNotNull null
            val image = link.selectFirst("img")
            book(
                title = link.selectFirst("h3")?.text()?.trim()?.ifBlank { null }
                    ?: image?.attr("alt")?.trim()
                    ?: return@mapNotNull null,
                url = path,
                coverUrl = resolveCover(image)
            )
        }
    }

    private fun resolveCover(image: Element?): String? {
        val raw = image?.imageUrl() ?: return null
        val embedded = NEXT_IMAGE_URL.find(raw)?.groupValues?.get(1) ?: return raw.takeIf { it.startsWith("http") }
        val file = URLDecoder.decode(embedded, "UTF-8")
        if (file.isEmpty()) return null
        return absolute(file)
    }

    private companion object {
        val CHAPTER_NUMBER = Regex("""/chapter/(\d+)""")
        val NEXT_IMAGE_URL = Regex("""[?&]url=([^&]+)""")
    }
}
