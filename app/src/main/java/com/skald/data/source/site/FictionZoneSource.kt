/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/fictionzone.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jsoup.Connection
import org.jsoup.Jsoup

/**
 * Every read goes through the site's own `__api_party` proxy: a JSON POST
 * naming the inner GET path, answered with `{data: …}`. Chapter URLs carry
 * the novel/chapter ids so the text fetch can re-route through the same
 * proxy.
 */
class FictionZoneSource(baseUrl: String = "https://fictionzone.net") : HtmlSource(
    SiteConfig(id = "fictionzone", name = "Fiction Zone", baseUrl = baseUrl)
) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseBrowse(
            api("/platform/browse?page=1&page_size=20&sort_by=bookmark_count&sort_order=desc&include_genres=true")
        )

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return parseBrowse(
            api(
                "/platform/browse?search=${encode(term)}&page=1&page_size=20" +
                    "&search_in_synopsis=true&sort_by=bookmark_count&sort_order=desc&include_genres=true"
            )
        )
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val slug = book.remoteId.substringAfter("novel/").trim('/')
        if (slug.isEmpty()) return emptyList()

        val details = api("/platform/novel-details?slug=$slug").obj("data")
        val novelId = details?.str("id").orEmpty()
        if (novelId.isEmpty()) return emptyList()

        val listing = api("/platform/chapter-lists?novel_id=$novelId").obj("data")
        return listing?.arr("chapters").orEmpty().mapIndexedNotNull { index, element ->
            val chapter = element as? JsonObject ?: return@mapIndexedNotNull null
            val chapterId = chapter.str("chapter_id")
            if (chapterId.isEmpty()) return@mapIndexedNotNull null
            OnlineChapter(
                index = index,
                title = chapter.str("title").ifBlank { "Chapter ${chapter.str("chapter_number")}" },
                url = absolute("/platform/chapter-content?novel_id=$novelId&chapter_id=$chapterId")
            )
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val innerPath = url.removePrefix(config.site)
        val content = api(innerPath).obj("data")?.str("content").orEmpty()
        if (content.isBlank()) return ""
        return content.split('\n')
            .mapNotNull { line -> line.trim().takeIf { it.isNotEmpty() } }
            .joinToString("\n\n")
    }

    /** Wraps [innerPath] in the site's JSON proxy envelope and unwraps `data`. */
    private fun api(innerPath: String): JsonObject {
        val payload = buildJsonObject {
            put("path", innerPath)
            put(
                "headers",
                buildJsonArray {
                    add(JsonArray(listOf(JsonPrimitive("content-type"), JsonPrimitive("application/json"))))
                    add(JsonArray(listOf(JsonPrimitive("x-request-time"), JsonPrimitive(Instant.now().toString()))))
                }
            )
            put("method", "GET")
        }.toString()

        val body = try {
            Jsoup.connect(config.site + "/api/__api_party/fictionzone")
                // The proxy envelope is a POST; its inner "method" names the proxied GET.
                .method(Connection.Method.POST)
                .requestBody(payload)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .ignoreContentType(true)
                .execute()
                .body()
                .orEmpty()
        } catch (e: Exception) {
            throw IOException("Fiction Zone proxy request failed.", e)
        }
        return runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrElse { throw IOException("Fiction Zone returned invalid JSON.", it) }
    }

    private fun parseBrowse(response: JsonObject): List<OnlineBook> =
        response.obj("data")?.arr("novels").orEmpty().mapNotNull { element ->
            val novel = element as? JsonObject ?: return@mapNotNull null
            val image = novel.str("image")
            book(
                title = novel.str("title"),
                url = "novel/${novel.str("slug")}",
                coverUrl = image.ifEmpty { null }
                    ?.let { "https://cdn.fictionzone.net/insecure/rs:fill:165:250/$it.webp" }
            )
        }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()
}
