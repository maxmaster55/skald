/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/genesis.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Connection
import org.jsoup.Jsoup

/**
 * Directus-backed catalogue plus a Supabase reader: chapter bodies live in a
 * public Supabase REST table whose publishable key is embedded in one of the
 * viewer page's script bundles.
 */
class GenesisSource(baseUrl: String = "https://genesistudio.com") : HtmlSource(
    SiteConfig(id = "genesistudio", name = "Genesis", baseUrl = baseUrl)
) {

    private val json = Json { ignoreUnknownKeys = true }

    /** Supabase endpoint + publishable key scraped from the viewer bundles. */
    private class SupabaseKey(val base: String, val key: String)

    /**
     * Cached for the session: scraping it costs the viewer page plus up to
     * [MAX_SCRIPT_PROBES] bundles, which used to happen on every chapter.
     */
    @Volatile
    private var cachedKey: SupabaseKey? = null

    /** One scrape at a time, so parallel chapter fetches share the result. */
    private val keyMutex = Mutex()

    private val api = "https://api.genesistudio.com"

    override suspend fun fetchPopular(): List<OnlineBook> = catalogue()

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = normalize(query)
        if (term.isEmpty()) return emptyList()
        return catalogue().filter { normalize(it.title).contains(term) }
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val abbreviation = book.remoteId.substringAfter("/novels/").trim('/')
        if (abbreviation.isEmpty()) return emptyList()

        val novel = runCatching {
            jsonArray("${config.site}/api/directus/novels/by-abbreviation/$abbreviation").firstOrNull()
        }.getOrNull() as? JsonObject ?: return emptyList()
        val novelId = novel.str("id")

        val listing = runCatching {
            json.parseToJsonElement(fetchString("${config.site}/api/novels-chapter/$novelId")).jsonObject
        }.getOrNull()?.obj("data")?.arr("chapters") ?: return emptyList()

        return listing.mapIndexedNotNull { index, element ->
            val chapter = element as? JsonObject ?: return@mapIndexedNotNull null
            val id = chapter.str("id")
            if (id.isEmpty()) return@mapIndexedNotNull null
            val title = chapter.str("chapter_title").ifBlank { "Chapter ${chapter.str("chapter_number")}" }
            OnlineChapter(
                index = index,
                title = if (chapter.str("isUnlocked") == "true") title else "🔒 $title",
                url = absolute("/viewer/$id")
            )
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val id = url.substringAfter("/viewer/", "")
        if (id.isEmpty()) return ""

        var key = supabaseKey(url, stale = null)
        var response = chapterRequest(key, id)
        if (response.statusCode() in KEY_REJECTED) {
            // The key rotates on site deploys: drop it, re-scrape once, retry.
            key = supabaseKey(url, stale = key)
            response = chapterRequest(key, id)
        }
        if (response.statusCode() !in 200..299) {
            throw IOException("Genesis chapter request failed with HTTP ${response.statusCode()}.")
        }
        val body = response.body().orEmpty()

        val rows = runCatching { json.parseToJsonElement(body) as? JsonArray }.getOrNull() ?: return ""
        return (rows.firstOrNull() as? JsonObject)
            ?.str("chapter_content")
            ?.trim()
            .orEmpty()
    }

    /**
     * The cached key, or a freshly scraped one when there is none yet or the
     * cached one is [stale] (rejected by Supabase). A caller that lost the race
     * reuses the key another fetch already refreshed instead of scraping again.
     */
    private suspend fun supabaseKey(viewerUrl: String, stale: SupabaseKey?): SupabaseKey =
        keyMutex.withLock {
            val current = cachedKey
            if (current != null && current !== stale) return@withLock current
            cachedKey = null
            scrapeKey(viewerUrl).also { cachedKey = it }
        }

    private fun chapterRequest(key: SupabaseKey, id: String): Connection.Response {
        val query = "select=id,chapter_title,chapter_number,chapter_content,status,novel" +
            "&id=eq.$id&status=eq.released"
        return try {
            Jsoup.connect("${key.base}/rest/v1/chapters?$query")
                .header("apikey", key.key)
                .header("x-client-info", "supabase-ssr/0.7.0 createBrowserClient")
                .referrer(config.site)
                .ignoreContentType(true)
                .ignoreHttpErrors(true)
                .execute()
        } catch (e: Exception) {
            throw IOException("Genesis chapter request failed.", e)
        }
    }

    /** The viewer bundles carry the publishable Supabase key; probe them. */
    private fun scrapeKey(url: String): SupabaseKey {
        var externalApi: String? = null
        var apiKey: String? = null
        run loop@{
            Jsoup.parse(fetchString(url)).select("head script[src]").mapNotNull {
                it.attr("src").takeIf { src -> src.isNotEmpty() }
            }.distinct().take(MAX_SCRIPT_PROBES).forEach { src ->
                val code = runCatching {
                    fetchString(if (src.startsWith("http")) src else config.site + src)
                }.getOrDefault("")
                if (!code.contains("sb_publishable")) return@forEach
                for (segment in code.split(';')) {
                    if (segment.contains("sb_publishable")) {
                        for (part in segment.split('"')) {
                            if (part.contains("https") || part.startsWith("http://")) externalApi = part
                            if (part.contains("sb_publishable")) apiKey = part
                        }
                        return@loop
                    }
                }
            }
        }
        val base = externalApi ?: throw IOException("Genesis API key not found.")
        val key = apiKey ?: throw IOException("Genesis API key not found.")
        return SupabaseKey(base.trimEnd('/'), key)
    }

    private fun catalogue(): List<OnlineBook> =
        runCatching {
            jsonArray(
                "${config.site}/api/directus/novels" +
                    "?status=published&fields=%5B%22id%22,%22novel_title%22,%22cover%22,%22abbreviation%22%5D&limit=-1"
            )
        }.getOrDefault(emptyList()).mapNotNull { element ->
            val novel = element as? JsonObject ?: return@mapNotNull null
            val abbreviation = novel.str("abbreviation").trim()
            if (abbreviation.isEmpty()) return@mapNotNull null
            book(
                title = novel.str("novel_title"),
                url = "/novels/$abbreviation",
                coverUrl = novel.str("cover").ifEmpty { null }
                    ?.let { "$api/storage/v1/object/public/directus/$it.png" }
            )
        }

    private fun normalize(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9]"), "")

    private fun jsonArray(url: String): JsonArray =
        runCatching { json.parseToJsonElement(fetchString(url)) as? JsonArray }
            .getOrNull()
            ?: throw IOException("Genesis returned invalid JSON.")

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()

    private companion object {
        const val MAX_SCRIPT_PROBES = 15
        /** Supabase answers a rotated/invalid publishable key with one of these. */
        val KEY_REJECTED = setOf(401, 403)
    }
}
