/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'multisrc/hotnovelpub/template.ts' (MIT).

package com.skald.data.source.html

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * HotNovelPub and EzNovels: the web pages are thin shells around a JSON API
 * living on the `api.` subdomain, so everything goes through that.
 */
class HotNovelPubSource(config: SiteConfig) : HtmlSource(config) {

    private val apiSite: String get() = config.baseUrl.replace("://", "://api.")
    private val langCode: String get() = if (config.lang.equals("ru", true)) "ru" else "en"

    override suspend fun fetchPopular(): List<OnlineBook> {
        val root = fetchJson("$apiSite/books/hot/?page=0&limit=20")
        val entries = root["data"]?.jsonObject?.get("books")?.jsonObject
            ?.get("data")?.jsonArray
            ?: return emptyList()
        return entries.mapNotNull { item ->
            val entry = item.jsonObject
            val slug = entry.string("slug") ?: return@mapNotNull null
            book(
                title = entry.string("name") ?: return@mapNotNull null,
                url = absolute("/$slug"),
                coverUrl = entry.string("image")?.let { absolute(it) }
            )
        }
    }

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        // The upstream plugin posts JSON; the shared client labels the body as
        // form-encoded, which this endpoint tolerates.
        val body = fetchString(
            "$apiSite/search",
            referer = config.site,
            postBody = buildJsonObject { put("key_search", query) }.toString()
        )
        val root = parse(body)
        val entries = root["data"]?.jsonObject?.get("books")?.jsonArray ?: return emptyList()
        return entries.mapNotNull { item ->
            val entry = item.jsonObject
            book(
                title = entry.string("name") ?: return@mapNotNull null,
                url = absolute("/${entry.string("slug").orEmpty()}")
            )
        }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val slug = book.url.substringAfter(config.site).trim('/')
        val root = fetchJson("$apiSite/book/${encode(slug)}")
        val chapters = root["data"]?.jsonObject?.get("chapters")?.jsonArray ?: return emptyList()
        return chapters.mapIndexedNotNull { index, item ->
            val chapter = item.jsonObject
            val chapterSlug = chapter.string("slug") ?: return@mapIndexedNotNull null
            OnlineChapter(
                index = index,
                title = chapter.string("title")?.ifBlank { null } ?: "Chapter",
                url = absolute("/$chapterSlug")
            )
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        var text = document(url).selectFirst("#content-item").readableText()
        // The page only renders part of the chapter; the rest arrives as
        // paragraphs from a JSON side-channel.
        runCatching {
            val slug = url.substringAfter(config.site).trim('/')
            val root = fetchJson("${config.site}/server/getContent?slug=${encode(slug)}")
            val extra = root["data"]?.jsonArray
                ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.content }
                .orEmpty()
            if (extra.isNotEmpty()) text += "\n\n" + extra.joinToString("\n\n")
        }
        return text.replace(COPYRIGHT_NOTICE, "").trim()
    }

    private fun parse(body: String): JsonObject = runCatching {
        json.parseToJsonElement(body).jsonObject
    }.getOrDefault(JsonObject(emptyMap()))

    private fun fetchJson(target: String): JsonObject = parse(fetchString(target))

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private companion object {
        val json = Json
        val COPYRIGHT_NOTICE = Regex("(?i)\\.?\\s*copy right hot novel pub")
    }
}
