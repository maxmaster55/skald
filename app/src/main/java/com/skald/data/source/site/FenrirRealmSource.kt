/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/fenrirrealm.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup

/**
 * JSON-API catalogue (`/api/series/filter`) with chapter bodies served either
 * as TipTap document JSON or as anti-scrape-watermarked HTML.
 */
class FenrirRealmSource : HtmlSource(
    SiteConfig(id = "fenrir", name = "Fenrir Realm", baseUrl = "https://fenrirealm.com")
) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseNovels(filterApi(null))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        var novels = parseNovels(filterApi(term))
        // Retry with the longest word when the exact phrase finds nothing.
        if (novels.isEmpty()) {
            val fallback = term.split(' ').firstOrNull { it.length > FALLBACK_WORD_LENGTH } ?: return emptyList()
            novels = parseNovels(filterApi(fallback))
        }
        return novels
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val slug = book.remoteId.trim('/')
        val response = runCatching {
            json.parseToJsonElement(fetchString("${config.site}/api/new/v2/series/$slug/chapters"))
        }.getOrNull() as? JsonArray ?: return emptyList()

        data class Entry(val order: Long, val chapter: OnlineChapter)

        return response.mapNotNull { element ->
            val chapter = element as? JsonObject ?: return@mapNotNull null
            val id = chapter.str("id")
            if (id.isEmpty()) return@mapNotNull null
            val number = chapter.str("number").toDoubleOrNull() ?: 0.0
            val groupIndex = chapter.obj("group")?.str("index")?.toDoubleOrNull()
            val rawTitle = chapter.str("title").trim()
            val name = buildString {
                if (chapter.obj("locked") != null) append("🔒 ")
                if (groupIndex != null) append("Vol ${groupIndex.toInt()} ")
                append("Chapter ${number.toInt()}")
                if (rawTitle.isNotEmpty() && rawTitle != "Chapter ${number.toInt()}") {
                    append(" - ").append(rawTitle.replace(Regex("^chapter [0-9]+ . ", RegexOption.IGNORE_CASE), ""))
                }
            }
            Entry(
                // Volumes restart numbering, so weight each group above the last.
                order = number.toLong() + (groupIndex?.toLong() ?: 0L) * 10000L,
                chapter = OnlineChapter(index = 0, title = name, url = absolute("api/new/v2/chapters/$id"))
            )
        }.sortedBy { it.order }.mapIndexed { index, entry ->
            entry.chapter.copy(index = index)
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val content = runCatching {
            json.parseToJsonElement(fetchString(url)).jsonObject.str("content")
        }.getOrDefault("")
        if (content.isBlank()) return ""

        // Attempt 1: stringified TipTap JSON AST.
        runCatching {
            val doc = json.parseToJsonElement(content).jsonObject
            if (doc.str("type") == "doc") return renderTiptap(doc.arr("content"))
        }

        // Attempt 2: plain HTML with anti-scraping watermarks.
        val page = Jsoup.parse(content)
        page.select("div[aria-hidden=\"true\"], p[aria-hidden=\"true\"], .reader-attribution, [data-fr-attr], style").remove()
        page.select("p, div, span, small").forEach { element ->
            val trimmed = element.text().trim()
            if (trimmed.startsWith("Copy reference:") || trimmed.startsWith("Bookmark:")) element.remove()
        }
        return page.body().readableText()
    }

    private fun renderTiptap(blocks: List<JsonElement>): String =
        blocks.mapNotNull { element ->
            val node = element as? JsonObject ?: return@mapNotNull null
            when (node.str("type")) {
                "paragraph" -> node.arr("content")
                    .joinToString("") { child -> ((child as? JsonObject)?.str("text")).orEmpty() }
                    .trim()
                    .takeIf { it.isNotEmpty() }
                "heading" -> node.arr("content")
                    .joinToString("") { child -> ((child as? JsonObject)?.str("text")).orEmpty() }
                    .trim()
                    .takeIf { it.isNotEmpty() }
                else -> null
            }
        }.joinToString("\n\n")

    private fun filterApi(searchTerm: String?): JsonObject {
        val builder = StringBuilder("${config.site}/api/series/filter?page=1&per_page=20&status=any&order=popular")
        searchTerm?.let { builder.append("&search=").append(encode(it)) }
        return runCatching {
            json.parseToJsonElement(fetchString(builder.toString())).jsonObject
        }.getOrElse { throw IOException("Fenrir Realm returned invalid JSON.", it) }
    }

    private fun parseNovels(response: JsonObject): List<OnlineBook> =
        response.arr("data").mapNotNull { element ->
            val novel = element as? JsonObject ?: return@mapNotNull null
            book(
                title = novel.str("title"),
                url = novel.str("slug"),
                coverUrl = novel.str("cover").ifEmpty { null }?.let { absolute(it) },
                author = novel.obj("user")?.str("name")?.ifEmpty { novel.obj("user")?.str("username") } ?: ""
            )
        }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()

    private companion object {
        const val FALLBACK_WORD_LENGTH = 3
    }
}
