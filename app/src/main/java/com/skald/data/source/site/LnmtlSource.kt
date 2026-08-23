/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/lnmtl.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * LnMTL serves machine-translated novels one volume at a time: the volume ids
 * hide in a `lnmtl.volumes` script blob, chapters paginate behind
 * `chapter?volumeId=…` (rate-limited — requests are spaced out), and chapter
 * bodies are sequences of `<sentence class="translated">` elements.
 */
class LnmtlSource : HtmlSource(
    SiteConfig(id = "lnmtl", name = "LnMTL", baseUrl = "https://lnmtl.com/")
) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseMediaList(document("${config.site}novel?orderBy=favourites&order=desc&filter=all&page=1"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim().lowercase()
        if (term.isEmpty()) return emptyList()

        // The homepage prefetches its novel index as JSON; the path sits in a
        // footer script.
        val home = fetchString(config.site)
        val listPath = PREFETCH_PATTERN.find(home)?.groupValues?.get(1) ?: return emptyList()
        val index = runCatching {
            json.parseToJsonElement(fetchString(config.site + listPath)) as? JsonArray
        }.getOrNull() ?: return emptyList()

        return index.mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val name = entry.str("name")
            if (!name.lowercase().contains(term)) return@mapNotNull null
            book(title = name, url = "novel/${entry.str("slug")}", coverUrl = entry.str("image").ifEmpty { null })
        }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val html = fetchString(book.url)
        val volumesBlob = VOLUMES_PATTERN.find(html)?.groupValues?.get(1) ?: return emptyList()
        val volumes = runCatching {
            json.parseToJsonElement(volumesBlob) as? JsonArray
        }.getOrNull() ?: return emptyList()

        val chapters = mutableListOf<OnlineChapter>()
        for (element in volumes) {
            val volume = element as? JsonObject ?: continue
            val volumeId = volume.str("id")
            if (volumeId.isEmpty()) continue

            for (page in 1..MAX_CHAPTER_PAGES_PER_VOLUME) {
                delay(CHAPTER_REQUEST_SPACING_MS)
                val data = runCatching {
                    json.parseToJsonElement(
                        fetchString("${config.site}chapter?volumeId=$volumeId&page=$page")
                    ).jsonObject
                }.getOrNull() ?: break

                for (chapterElement in data.arr("data")) {
                    val chapter = chapterElement as? JsonObject ?: continue
                    val slug = chapter.str("slug")
                    if (slug.isEmpty()) continue
                    val number = chapter.str("number")
                    val title = chapter.str("title")
                    val label = if (title.isBlank()) "#$number" else "#$number - $title"
                    chapters.add(
                        OnlineChapter(
                            index = chapters.size,
                            title = label,
                            url = absolute("chapter/$slug")
                        )
                    )
                }

                if (data.arr("data").isEmpty()) break
                if (page >= (data.str("last_page").toDoubleOrNull() ?: 1.0).toInt()) break
            }
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        val sentences = page.select("sentence.translated")
        if (sentences.isEmpty()) return ""
        return sentences.joinToString("\n") { it.text().trim() }
            .replace('„', '“')
    }

    private fun parseMediaList(page: Document): List<OnlineBook> =
        page.select("div.media-left").mapNotNull { block ->
            val anchor = block.selectFirst("a[href]") ?: return@mapNotNull null
            val img = block.selectFirst("img") ?: return@mapNotNull null
            book(
                title = img.attr("alt"),
                url = anchor.attr("href"),
                coverUrl = img.attr("src").ifEmpty { null }
            )
        }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.arr(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()

    private companion object {
        const val MAX_CHAPTER_PAGES_PER_VOLUME = 8
        const val CHAPTER_REQUEST_SPACING_MS = 1000L
        val VOLUMES_PATTERN = Regex("""lnmtl\.volumes = (.+])(?=;)""")
        val PREFETCH_PATTERN = Regex("""prefetch: '/([^']*?\.json)""")
    }
}
