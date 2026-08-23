/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/divinedaolibrary.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup

/**
 * WordPress site driven through its REST API: the catalogue is the `/novels`
 * page's grouped link lists, each novel's metadata and chapter links come from
 * `wp-json/wp/v2/pages?slug=`, and future (unpublished) chapters are trimmed
 * off using the newest published post in the novel's own category.
 */
class DivineDaoLibrarySource : HtmlSource(
    SiteConfig(id = "DDL.com", name = "Divine Dao Library", baseUrl = "https://www.divinedaolibrary.com/")
) {

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var novelsCache: List<Triple<String, String, String>>? = null

    private val itemCache = ConcurrentHashMap<String, OnlineBook>()

    override suspend fun fetchPopular(): List<OnlineBook> =
        allNovels().mapNotNull { grabCachedNovel(it.third) }

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim().lowercase()
        if (term.isEmpty()) return emptyList()
        return allNovels()
            .filter { it.second.lowercase().contains(term) }
            .mapNotNull { grabCachedNovel(it.third) }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> =
        grabNovel(book.remoteId, getChapters = true).second

    override suspend fun fetchChapterText(url: String): String {
        val slug = url.substringAfter(config.site, "").trim('/')
        if (slug.isEmpty()) return ""
        val posts = jsonArray("${config.site}/wp-json/wp/v2/posts?slug=${encode(slug)}")
        val post = posts.firstOrNull() as? JsonObject ?: return ""
        val html = post.obj("content")?.str("rendered").orEmpty()
        if (html.isBlank()) return ""
        return Jsoup.parse(html).body().readableText()
    }

    /** (category, name, path) rows of every novel linked from the /novels page. */
    private fun allNovels(): List<Triple<String, String, String>> {
        novelsCache?.let { return it }
        synchronized(this) {
            novelsCache?.let { return it }
            val page = document(absolute("novels"))
            val rows = mutableListOf<Triple<String, String, String>>()
            for (list in page.select(".entry-content ul")) {
                val category = list.previousElementSibling()?.text()?.trim().orEmpty()
                for (anchor in list.select("a")) {
                    val path = sitePath(anchor.attr("href")) ?: continue
                    val name = anchor.text().trim()
                    if (name.isEmpty()) continue
                    rows.add(Triple(category, name, path))
                }
            }
            novelsCache = rows
            return rows
        }
    }

    private fun grabCachedNovel(path: String): OnlineBook? {
        itemCache[path]?.let { return it }
        val novel = grabNovel(path, getChapters = false).first ?: return null
        itemCache[path] = novel
        return novel
    }

    /** Novel metadata from the WP REST page record, plus chapter links when asked. */
    private fun grabNovel(path: String, getChapters: Boolean): Pair<OnlineBook?, List<OnlineChapter>> {
        val pages = runCatching {
            jsonArray("${config.site}/wp-json/wp/v2/pages?slug=${encode(path)}")
        }.getOrDefault(emptyList())
        val page = pages.firstOrNull() as? JsonObject ?: return null to emptyList()

        val contentHtml = page.obj("content")?.str("rendered").orEmpty()
        val content = Jsoup.parse(contentHtml)
        val image = content.selectFirst("img")
        val cover = image?.attr("data-lazy-src")?.trim()?.takeIf { it.isNotEmpty() }
            ?: image?.attr("src")?.trim()?.takeIf { it.isNotEmpty() }
        val author = content.selectFirst("h3")?.text()
            ?.replace(Regex("^Author:\\s*"), "")?.trim().orEmpty()

        val title = page.obj("title")?.str("rendered").orEmpty()
        val novel = book(title = title, url = path, coverUrl = cover?.let { absolute(it) }, author = author)

        if (!getChapters || novel == null) return novel to emptyList()

        val linked = content.select("li > span > a").mapNotNull { anchor ->
            val chapterPath = sitePath(anchor.attr("href")) ?: return@mapNotNull null
            chapterPath to anchor.text().trim()
        }
        val lastSlug = findLatestChapter(path)
        val truncated = lastSlug?.let { slug -> linked.indexOfFirst { it.first == slug } }
        val kept = if (truncated != null && truncated >= 0) linked.take(truncated + 1) else linked
        return novel to kept.mapIndexed { index, (chapterPath, name) ->
            OnlineChapter(
                index = index,
                title = name.ifBlank { "Chapter ${index + 1}" },
                url = absolute(chapterPath)
            )
        }
    }

    private fun findLatestChapter(path: String): String? {
        val categories = runCatching {
            jsonArray("${config.site}/wp-json/wp/v2/categories?slug=${encode(path)}")
        }.getOrDefault(emptyList())
        val category = categories.firstOrNull() as? JsonObject ?: return null
        val id = category.str("id")
        if (id.isEmpty()) return null
        val posts = runCatching {
            jsonArray("${config.site}/wp-json/wp/v2/posts?categories=$id&per_page=1")
        }.getOrDefault(emptyList())
        val post = posts.firstOrNull() as? JsonObject ?: return null
        return post.str("slug").ifEmpty { null }
    }

    /** Paths are only trusted for links back onto this host (Patreon exists). */
    private fun sitePath(url: String): String? {
        val root = config.site + "/"
        if (!url.startsWith(root)) return null
        return url.substring(root.length).trim('/').takeIf { it.isNotEmpty() }
    }

    private fun jsonArray(url: String): JsonArray =
        runCatching {
            json.parseToJsonElement(fetchString(url)) as? JsonArray ?: JsonArray(emptyList())
        }.getOrElse { throw IOException("Divine Dao Library returned invalid JSON.", it) }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
}
