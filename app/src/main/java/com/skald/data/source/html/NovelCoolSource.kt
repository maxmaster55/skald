/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'multisrc/novelcool/template.ts' (MIT).

package com.skald.data.source.html

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.data.source.SourceKeys
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * NovelCool (English and Russian portals) serves everything through the
 * `api.novelcool.com` mobile-app API: form-encoded POSTs answering JSON.
 */
class NovelCoolSource(config: SiteConfig) : HtmlSource(config) {

    private val langCode: String get() = config.opt("langCode") ?: "en"

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseNovels(
            apiPost(
                "/elite/hot",
                mapOf(
                    "lc_type" to "novel",
                    "lang" to langCode,
                    "page" to "1",
                    "page_size" to PAGE_SIZE
                )
            )
        )

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseNovels(
            apiPost(
                "/book/search/",
                mapOf(
                    "keyword" to query,
                    "lc_type" to "novel",
                    "lang" to langCode,
                    "page" to "1",
                    "page_size" to PAGE_SIZE
                )
            )
        )

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val bookId = book.url.substringAfter("id=", "").ifBlank { return emptyList() }
        val root = apiPost(
            "/chapter/book_list/",
            mapOf("book_id" to bookId, "lang" to langCode)
        )
        val chapters = root["list"]?.jsonArray ?: return emptyList()
        return chapters.mapNotNull { item ->
                val chapter = item.jsonObject
                // Locked chapters would only answer with an upsell page.
                if (chapter.boolean("is_locked") == true) return@mapNotNull null
                val chapterId = chapter.string("id") ?: return@mapNotNull null
                absolute("/chapter/$chapterId") to
                    (chapter.string("title")?.ifBlank { null } ?: "Chapter")
            }
            .asReversed()
            .mapIndexed { index, (url, title) -> OnlineChapter(index = index, title = title, url = url) }
    }

    override suspend fun fetchChapterText(url: String): String {
        val chapterId = url.substringAfterLast('/')
        val root = apiPost("/chapter/info/", mapOf("chapter_id" to chapterId, "lang" to langCode))
        val html = root["info"]?.jsonObject?.string("content").orEmpty()
        if (html.isBlank()) return ""
        return org.jsoup.Jsoup.parse(html).body().readableText()
    }

    /** Cards carry their site URL in `visit_path`; the numeric id rides as `?id=`. */
    private fun parseNovels(root: JsonObject): List<OnlineBook> {
        val entries = root["list"]?.jsonArray ?: return emptyList()
        return entries.mapNotNull { item ->
            val entry = item.jsonObject
            val visitPath = entry.string("visit_path") ?: return@mapNotNull null
            book(
                title = entry.string("name") ?: return@mapNotNull null,
                url = "${visitPath.trimEnd('/')}?id=${entry.string("id").orEmpty()}",
                coverUrl = entry.string("cover")
            )
        }
    }

    override val isEnabled: Boolean
        get() = SourceKeys.get(SourceKeys.NOVELCOOL_APP_ID).isNotEmpty() &&
            SourceKeys.get(SourceKeys.NOVELCOOL_SECRET).isNotEmpty()

    private fun apiPost(endpoint: String, params: Map<String, String>): JsonObject = runCatching {
        val form = linkedMapOf(
            "appId" to SourceKeys.require(SourceKeys.NOVELCOOL_APP_ID, "NovelCool"),
            "secret" to SourceKeys.require(SourceKeys.NOVELCOOL_SECRET, "NovelCool"),
            "package_name" to PACKAGE_NAME
        ) + params
        val body = form.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
        json.parseToJsonElement(fetchString(API_SITE + endpoint, referer = config.site, postBody = body))
            .jsonObject
    }.getOrElse { if (it is com.skald.data.source.MissingSourceKeyException) throw it else JsonObject(emptyMap()) }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonObject.boolean(key: String): Boolean? = string(key)?.toBooleanStrictOrNull()

    private companion object {
        val json = Json
        const val API_SITE = "https://api.novelcool.com"
        const val PAGE_SIZE = "20"

        /**
         * App identity the upstream plugin's generator hardcodes for its Android
         * client; the endpoints reject calls without it.
         */
        const val PACKAGE_NAME = "com.zuoyou.novel"
    }
}
