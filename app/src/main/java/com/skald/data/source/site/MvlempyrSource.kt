/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/mvlempyr.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException
import java.math.BigInteger
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup

/**
 * Reading site with a split brain: the catalogue lives on a companion
 * WordPress host, and a novel page's numeric code must be run through a
 * modular-exponentiation transform to find its chapters there.
 */
class MvlempyrSource : HtmlSource(
    SiteConfig(id = "mvlempyr.com", name = "MVLEMPYR", baseUrl = "https://www.mvlempyr.io/")
) {

    private val json = Json { ignoreUnknownKeys = true }

    private val chapterSite = "https://chap.heliosarchive.online/"

    @Volatile
    private var catalogueCache: List<OnlineBook>? = null

    override suspend fun fetchPopular(): List<OnlineBook> =
        allNovels()

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim().lowercase()
        if (term.isEmpty()) return emptyList()
        return allNovels().filter { it.title.lowercase().contains(term) }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = document(book.url)
        val code = page.selectFirst("#novel-code")?.text()?.trim()?.toIntOrNull()
            ?: return emptyList()
        val transformedTag = convertNovelId(code)

        var pageNumber = 1
        val chapters = mutableListOf<OnlineChapter>()
        while (pageNumber <= MAX_POST_PAGES) {
            val response = try {
                Jsoup.connect(
                    "${chapterSite}wp-json/wp/v2/posts?tags=$transformedTag&per_page=500&page=$pageNumber"
                ).ignoreContentType(true).execute()
            } catch (e: Exception) {
                throw IOException("MVLEMPYR chapters request failed.", e)
            }
            val posts = runCatching {
                json.parseToJsonElement(response.body().orEmpty()) as? JsonArray
            }.getOrNull() ?: break

            for (element in posts) {
                val post = element as? JsonObject ?: continue
                val acf = post.obj("acf") ?: continue
                val name = acf.str("ch_name").trim()
                val novelCode = acf.str("novel_code")
                val number = acf.str("chapter_number")
                if (name.isEmpty() || novelCode.isEmpty() || number.isEmpty()) continue
                chapters.add(
                    OnlineChapter(
                        index = chapters.size,
                        title = name,
                        url = absolute("chapter/$novelCode-$number")
                    )
                )
            }

            val totalPages = response.header("X-Wp-Totalpages")?.toDoubleOrNull()?.toInt() ?: 1
            if (posts.isEmpty() || pageNumber >= totalPages) break
            pageNumber++
        }
        return chapters
    }

    override suspend fun fetchChapterText(url: String): String {
        val page = document(url)
        return page.selectFirst("#chapter > span").readableText()
    }

    /** The chapter host tags posts with 7^code mod 1999999997. */
    private fun convertNovelId(code: Int): BigInteger =
        BigInteger("7").modPow(BigInteger.valueOf(code.toLong()), BigInteger("1999999997"))

    private fun allNovels(): List<OnlineBook> {
        catalogueCache?.let { return it }
        synchronized(this) {
            catalogueCache?.let { return it }
            val body = runCatching {
                fetchString("${chapterSite}wp-json/wp/v2/mvl-novels?per_page=10000")
            }.getOrDefault("[]")
            val novels = runCatching {
                json.parseToJsonElement(body) as? JsonArray
            }.getOrNull() ?: emptyList()
            val books = novels.mapNotNull { element ->
                val novel = element as? JsonObject ?: return@mapNotNull null
                val slug = novel.str("slug")
                if (slug.isEmpty()) return@mapNotNull null
                book(
                    title = novel.str("name"),
                    url = "novel/$slug",
                    coverUrl = novel.str("novel-code").takeIf { it.isNotEmpty() }
                        ?.let { "https://assets.mvlempyr.app/images/600/$it.webp" }
                )
            }
            catalogueCache = books
            return books
        }
    }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private companion object {
        const val MAX_POST_PAGES = 10
    }
}
