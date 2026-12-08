/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'multisrc/rulate/template.ts' (MIT).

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
 * Rulate, Erolate and Bllate share a JSON API (`/api3/…`) with no HTML at all,
 * keyed by an app token the LNReader plugin ships in its generator.
 */
class RulateSource(config: SiteConfig) : HtmlSource(config) {

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseBooks(
            fetchJson(
                "${config.site}/api3/searchBooks?limit=40&page=1&sort=6&key=${key()}"
            )
        )

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        parseBooks(
            fetchJson(
                "${config.site}/api3/searchBooks?t=${encode(query)}&limit=40&page=1&key=${key()}"
            )
        )

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val bookId = book.url.substringAfterLast('/')
        val root = fetchJson(
            "${config.site}/api3/bookChapters?book_id=${encode(bookId)}&key=${key()}"
        )
        val chapters = root["response"]?.jsonArray ?: return emptyList()
        return chapters.mapNotNull { item ->
            val chapter = item.jsonObject
            // Paid or subscription-gated chapters answer with empty pages.
            if (chapter.boolean("can_read") != true || chapter.int("subscription") != 0) {
                return@mapNotNull null
            }
            val title = (chapter.string("title") ?: return@mapNotNull null).ifBlank { "Chapter" }
            OnlineChapter(
                index = 0,
                title = if (chapter.boolean("illustrated") == true) "$title 🖼️" else title,
                url = absolute("${book.url.trimEnd('/')}/${chapter.string("id").orEmpty()}")
            )
        }.mapIndexed { index, chapter -> chapter.copy(index = index) }
    }

    override suspend fun fetchChapterText(url: String): String {
        val bookId = url.substringBeforeLast('/').substringAfterLast('/')
        val chapterId = url.substringAfterLast('/')
        val root = fetchJson(
            "${config.site}/api3/chapter?book_id=${encode(bookId)}" +
                "&chapter_id=${encode(chapterId)}&key=${key()}"
        )
        val html = root["response"]?.jsonObject?.string("text").orEmpty()
        if (html.isBlank()) return ""
        return org.jsoup.Jsoup.parse(html).body().readableText()
    }

    /** `searchBooks` answers `{status, response: [{t_title?, s_title, id, img}]}`. */
    private fun parseBooks(root: JsonObject): List<OnlineBook> {
        if (root.string("status") != "success") return emptyList()
        val entries = root["response"]?.jsonArray ?: return emptyList()
        return entries.mapNotNull { item ->
            val entry = item.jsonObject
            book(
                title = entry.string("t_title") ?: entry.string("s_title") ?: return@mapNotNull null,
                url = absolute("/book/${entry.string("id").orEmpty()}"),
                coverUrl = entry.string("img")
            )
        }
    }

    private fun fetchJson(target: String): JsonObject = runCatching {
        json.parseToJsonElement(fetchString(target)).jsonObject
    }.getOrDefault(JsonObject(emptyMap()))

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonObject.int(key: String): Int? = string(key)?.toIntOrNull()

    private fun JsonObject.boolean(key: String): Boolean? = string(key)?.toBooleanStrictOrNull()

    override val isEnabled: Boolean get() = SourceKeys.get(SourceKeys.RULATE_KEY).isNotEmpty()

    private fun key(): String = SourceKeys.require(SourceKeys.RULATE_KEY, "Rulate")

    private companion object {
        val json = Json

        /** Public app key embedded in the upstream plugin's generator script. */
    }
}
