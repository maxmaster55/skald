/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/foxteller.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jsoup.Connection
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/**
 * Chapter bodies are double-obfuscated: the site hands out a `%R…&`-remapped
 * base64 blob from an `/aux_dem` JSON endpoint, which decodes to percent-encoded
 * UTF-8. Listings are ordinary HTML.
 */
class FoxtellerSource(baseUrl: String = "https://www.foxteller.com") : HtmlSource(
    SiteConfig(id = "foxteller", name = "Foxteller", baseUrl = baseUrl)
) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetchPopular(): List<OnlineBook> {
        val url = "${config.site}/library?sort=popularity"
        return parseLibrary(Jsoup.parse(checkCaptcha(fetchString(url)), url))
    }

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        val body = postJson(
            "${config.site}/search",
            buildJsonObject { put("query", term) }.toString(),
            referer = config.site
        )
        val page = Jsoup.parse(body)
        return page.select("a").mapNotNull { anchor ->
            val href = anchor.attr("href")
            val path = novelPath(href) ?: return@mapNotNull null
            val name = anchor.selectFirst("span.ellipsis-1")?.text()?.trim()
                ?: return@mapNotNull null
            book(
                title = name,
                url = "/novel/$path",
                coverUrl = anchor.selectFirst("img")?.attr("src")?.let { absolute(it) }
            )
        }
    }

    /** The slug is whatever follows `/novel/` in any absolute or relative href. */
    private fun novelPath(href: String): String? {
        val segments = href.split('/').filter { it.isNotEmpty() }
        val index = segments.indexOf("novel")
        if (index < 0 || index + 1 >= segments.size) return null
        return segments[index + 1]
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val novelId = book.remoteId.trim('/').substringAfter("novel/").substringBefore('/')
        if (novelId.isEmpty()) return emptyList()
        val page = document(book.url)
        return page.select("div.col-md-6 li").mapIndexedNotNull { index, row ->
            // Paid chapters carry a lock icon and are skipped entirely.
            if (row.selectFirst("i[class*=lock]") != null) return@mapIndexedNotNull null
            val anchor = row.selectFirst("a[href]") ?: return@mapIndexedNotNull null
            val href = anchor.attr("href").trim()
            if (!href.contains("/chapter/")) return@mapIndexedNotNull null
            OnlineChapter(
                index = index,
                title = anchor.text().trim().ifBlank { "Chapter ${index + 1}" },
                url = absolute(href)
            )
        }
    }

    override suspend fun fetchChapterText(url: String): String {
        val novelId = url.substringAfter("/novel/", "").substringBefore('/')
        if (novelId.isEmpty()) return ""
        val page = document(url)
        val chapterId = CHAPTER_ID_PATTERN.find(page.outerHtml())?.groupValues?.get(1)
            ?: throw IOException("Foxteller chapter id not found.")

        val payload = buildJsonObject { put("x1", novelId); put("x2", chapterId) }.toString()
        val response = postJson(
            "${config.site}/aux_dem",
            payload,
            referer = url
        )
        val aux = runCatching {
            json.parseToJsonElement(response).jsonObject.str("aux")
        }.getOrDefault("")
        if (aux.isEmpty() || aux == "null") return ""

        val normalized = AUX_ESCAPE_PATTERN.replace(aux) { match ->
            when (match.groupValues[1]) {
                "a" -> "A"
                "c" -> "B"
                "b" -> "C"
                "d" -> "D"
                "f" -> "E"
                "e" -> "F"
                else -> match.value
            }
        }
        return decodePercentedBase64(normalized)
    }

    private fun parseLibrary(page: Document): List<OnlineBook> =
        page.select("div.col-md-6").mapNotNull { card ->
            val anchor = card.selectFirst("a[href][title]") ?: return@mapNotNull null
            val path = novelPath(anchor.attr("href")) ?: return@mapNotNull null
            book(
                title = anchor.attr("title"),
                url = "/novel/$path",
                coverUrl = card.selectFirst("img.img-fluid")?.attr("src")?.let { absolute(it) }
            )
        }

    private fun checkCaptcha(html: String): String {
        val title = Jsoup.parse(html).selectFirst("title")?.text()?.trim()
        if (title != null && title in BOT_TITLES) {
            throw IOException("Foxteller served a bot check instead of content.")
        }
        return html
    }

    private fun postJson(url: String, payload: String, referer: String): String {
        try {
            return Jsoup.connect(url)
                .method(Connection.Method.POST)
                .requestBody(payload)
                .header("Content-Type", "application/json;charset=utf-8")
                .header("Accept", "application/json, text/plain, */*")
                .referrer(referer)
                .ignoreContentType(true)
                .execute()
                .body()
                .orEmpty()
        } catch (e: Exception) {
            throw IOException("Foxteller request failed.", e)
        }
    }

    /** The decoded base64 is a percent-escaped UTF-8 string; rebuild the bytes. */
    private fun decodePercentedBase64(encoded: String): String = runCatching {
        val cleaned = encoded.replace(Regex("\\s+"), "")
        val decodedText = Base64.getMimeDecoder().decode(cleaned).toString(Charsets.ISO_8859_1)
        val bytes = ByteArrayOutputStream()
        var i = 0
        while (i < decodedText.length) {
            if (decodedText[i] == '%' && i + 3 <= decodedText.length) {
                val value = decodedText.substring(i + 1, i + 3).toIntOrNull(16)
                if (value != null) {
                    bytes.write(value)
                    i += 3
                    continue
                }
            }
            bytes.write(decodedText[i].code and 0xFF)
            i++
        }
        String(bytes.toByteArray(), Charsets.UTF_8)
    }.getOrDefault("")

    private fun JsonObject.str(key: String): String {
        val value = this[key] ?: return ""
        if (value.toString() == "null") return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private companion object {
        val BOT_TITLES = setOf(
            "Bot Verification",
            "You are being redirected...",
            "Un instant...",
            "Just a moment...",
            "Redirecting..."
        )
        val CHAPTER_ID_PATTERN = Regex("""'chapter_id': '(\d+)'""")
        val AUX_ESCAPE_PATTERN = Regex("""%R([a-f])&""")
    }
}
