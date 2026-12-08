/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/wtrlab.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Connection
import org.jsoup.Jsoup

/**
 * WTR-LAB serves its catalogue through Next.js data files and its chapters
 * through a JSON reader API. Some bodies arrive AES-GCM encrypted ("arr:" /
 * "str:" payloads) with the key hidden in one of the page's JS bundles; those
 * decrypt on-device. Upstream then machine-translates the result through a
 * Google endpoint, which is deliberately not reproduced here — such chapters
 * stay in their source language instead.
 */
class WtrLabSource(baseUrl: String = "https://wtr-lab.com/") : HtmlSource(
    SiteConfig(id = "WTRLAB", name = "WTR-LAB", baseUrl = baseUrl)
) {
    private var baggage: String? = null
    private var trace: String? = null

    override suspend fun fetchPopular(): List<OnlineBook> =
        finderPage(orderBy = "update")

    /**
     * The finder is a static HTML shell; results live in the Next.js data
     * route, keyed by the buildId embedded in the shell's __NEXT_DATA__ JSON.
     */
    private fun finderPage(orderBy: String, text: String? = null): List<OnlineBook> {
        val buildId = runCatching {
            BUILD_ID.find(fetchString("${config.site}/en/novel-finder"))?.groupValues?.get(1)
        }.getOrNull().orEmpty()
        if (buildId.isEmpty()) return emptyList()

        val params = StringBuilder("orderBy=$orderBy&order=desc&status=all&release_status=all" +
            "&addition_age=all&page=1")
        if (!text.isNullOrBlank()) params.append("&text=").append(encode(text))
        val payload = runCatching {
            JSONObject(fetchString("${config.site}/_next/data/$buildId/en/novel-finder.json?$params"))
        }.getOrNull() ?: return emptyList()

        val series = payload.optJSONObject("pageProps")?.optJSONArray("series") ?: return emptyList()
        val seen = HashSet<String>()
        return (0 until series.length()).mapNotNull { i ->
            val entry = series.getJSONObject(i)
            val rawId = entry.optString("raw_id")
            if (!seen.add(rawId)) return@mapNotNull null
            book(
                title = entry.optJSONObject("data")?.optString("title").orEmpty(),
                url = "/en/serie-$rawId/${entry.optString("slug")}",
                coverUrl = entry.optJSONObject("data")?.optString("image")?.takeIf { it.isNotBlank() }
            )
        }
    }

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        if (query.isBlank()) emptyList() else finderPage(orderBy = "update", text = query)

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val match = SERIE_ID.find(book.remoteId) ?: return emptyList()
        val rawId = match.groupValues[1]
        val slug = match.groupValues[2]

        refreshTokens(book.url)
        val chapters = mutableListOf<OnlineChapter>()
        var start = 1
        while (start <= MAX_CHAPTERS) {
            val end = start + BATCH - 1
            val payload = runCatching {
                JSONObject(
                    apiGet("${config.site}/api/chapters/$rawId?start=$start&end=$end", referer = book.url)
                )
            }.getOrNull() ?: break
            val batch = payload.optJSONArray("chapters")
                ?: payload.optJSONObject("data")?.optJSONArray("chapters")
                ?: break
            if (batch.length() == 0) break
            for (i in 0 until batch.length()) {
                val chapter = batch.getJSONObject(i)
                val order = chapter.optInt("order", chapters.size + 1)
                chapters += OnlineChapter(
                    index = order,
                    title = chapter.optString("title").ifBlank {
                        chapter.optString("name").ifBlank { "Chapter $order" }
                    },
                    url = absolute("/en/serie-$rawId/$slug/chapter-$order")
                )
            }
            if (batch.length() < BATCH) break
            start += BATCH
        }
        return chapters.sortedBy { it.index }.mapIndexed { position, c -> c.copy(index = position) }
    }

    override suspend fun fetchChapterText(url: String): String {
        val match = CHAPTER_REF.find(url) ?: return ""
        val rawId = match.groupValues[1]
        val chapterNo = match.groupValues[2].toIntOrNull() ?: return ""

        var lines: JSONArray? = null
        var glossary: List<String> = emptyList()
        for (type in listOf("ai", "web")) {
            val payload = runCatching {
                JSONObject(
                    apiPost(
                        "${config.site}/api/reader/get",
                        referer = url,
                        body = JSONObject()
                            .put("translate", type)
                            .put("language", "en")
                            .put("raw_id", rawId.toInt())
                            .put("chapter_no", chapterNo)
                            .put("retry", false)
                            .put("force_retry", false)
                            .toString()
                    )
                )
            }.getOrNull()
            if (payload == null || payload.optBoolean("success", true).not()) continue
            val data = payload.optJSONObject("data")?.optJSONObject("data")
            val body = data?.opt("body")
            glossary = glossaryTerms(data)
            when (body) {
                is JSONArray -> { lines = body; break }
                is String -> if (body.startsWith("arr:") || body.startsWith("str:")) {
                    lines = decryptBody(body, url); break
                } else if (body.isNotBlank()) {
                    lines = JSONArray().put(body); break
                }
            }
        }
        lines ?: return ""

        val out = StringBuilder()
        for (i in 0 until lines.length()) {
            var line = lines.optString(i)
            if (glossary.isNotEmpty()) {
                line = GLOSSARY_REF.replace(line) { m ->
                    glossary.getOrElse(m.groupValues[1].toIntOrNull() ?: -1) { m.value }
                }
            }
            if (line.isNotBlank()) out.append(line).append("\n\n")
        }
        return out.toString().trim()
    }

    /** Encrypted bodies carry their IV/tag/ciphertext as three base64 parts. */
    private fun decryptBody(payload: String, chapterUrl: String): JSONArray? = runCatching {
        val isArray = payload.startsWith("arr:")
        val packed = payload.substring(4)
        val parts = packed.split(':')
        if (parts.size != 3) return null
        val decoder = Base64.getDecoder()
        val iv = decoder.decode(parts[0])
        val tag = decoder.decode(parts[1])
        val ciphertext = decoder.decode(parts[2])

        val key = encryptionKey(chapterUrl) ?: return null
        val keyBytes = key.take(32).toByteArray(Charsets.UTF_8)
        val combined = ciphertext + tag

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        val plain = String(cipher.doFinal(combined), Charsets.UTF_8)
        if (isArray) JSONArray(plain) else JSONArray().put(plain)
    }.getOrNull()

    /**
     * The decryption key is baked into one of the bundles the chapter page
     * loads, right after a distinctive TextEncoder call.
     */
    private fun encryptionKey(chapterUrl: String): String? {
        val page = runCatching { document(chapterUrl) }.getOrNull() ?: return null
        val sources = page.select("script[src]").map { it.attr("src") }.distinct()
        for (src in sources) {
            val code = runCatching {
                fetchString(if (src.startsWith("http")) src else absolute(src))
            }.getOrNull() ?: continue
            val index = code.indexOf(KEY_MARKER)
            if (index >= 0) return code.substring(index + KEY_MARKER.length, index + KEY_MARKER.length + KEY_LENGTH)
        }
        return null
    }

    /** Optional per-novel glossary maps numbered markers back to proper terms. */
    private fun glossaryTerms(data: JSONObject?): List<String> = runCatching {
        data?.optJSONObject("glossary_data")?.optJSONArray("terms")
            ?.let { terms -> (0 until terms.length()).map { terms.getJSONArray(it).optString(0) } }
    }.getOrNull() ?: emptyList()

    private fun refreshTokens(referer: String?) {
        if (baggage != null && trace != null) return
        val html = runCatching { fetchString(referer ?: "${config.site}/en") }.getOrDefault("")
        baggage = META_BAGGAGE.find(html)?.groupValues?.get(1) ?: baggage
        trace = META_TRACE.find(html)?.groupValues?.get(1) ?: trace
    }

    private fun apiGet(url: String, referer: String?): String =
        Jsoup.connect(url)
            .userAgent(BROWSER_UA)
            .referrer(referer ?: config.site)
            .apply { baggage?.let { header("baggage", it) }; trace?.let { header("sentry-trace", it) } }
            .ignoreContentType(true)
            .execute()
            .body()
            .orEmpty()

    private fun apiPost(url: String, referer: String?, body: String): String =
        Jsoup.connect(url)
            .userAgent(BROWSER_UA)
            .referrer(referer ?: config.site)
            .method(Connection.Method.POST)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .apply { baggage?.let { header("baggage", it) }; trace?.let { header("sentry-trace", it) } }
            .requestBody(body)
            .ignoreContentType(true)
            .execute()
            .body()
            .orEmpty()

    private companion object {
        const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
        const val BATCH = 500
        const val MAX_CHAPTERS = 5000
        const val KEY_MARKER = "TextEncoder().encode(\""
        /** Upstream slices 32 chars right after the marker's opening quote. */
        const val KEY_LENGTH = 32
        val BUILD_ID = Regex(""""buildId"\s*:\s*"([^"]+)"""")
        val SERIE_ID = Regex("""(?:serie|novel)-?(\d+)/([^/?#]+)""")
        val CHAPTER_REF = Regex("""serie-(\d+)/[^/]+/chapter-(\d+)""")
        val GLOSSARY_REF = Regex("""(?:wtr-lab\s+)?※([0-9]+)[⛬〓]""")
        val META_BAGGAGE = Regex("""<meta name="baggage" content="([^"]*)"""")
        val META_TRACE = Regex("""<meta name="sentry-trace" content="([^"]*)"""")
    }
}
