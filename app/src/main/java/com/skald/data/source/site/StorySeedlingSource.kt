/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/StorySeedling.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import org.json.JSONObject
import org.jsoup.Connection
import org.jsoup.Jsoup

/**
 * StorySeedling keeps everything behind WordPress-style ajax actions: listings,
 * tables of contents and even chapter bodies are POSTs, and chapter bodies come
 * back character-shifted by ~12030 code points to discourage scraping.
 */
class StorySeedlingSource(baseUrl: String = "https://storyseedling.com/") : HtmlSource(
    SiteConfig(id = "storyseedling", name = "StorySeedling", baseUrl = baseUrl)
) {
    private var nonce: String? = null

    override suspend fun fetchPopular(): List<OnlineBook> = browse(searchTerm = "")

    override suspend fun fetchSearch(query: String): List<OnlineBook> =
        if (query.isBlank()) emptyList() else browse(query)

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val page = fetchString(book.url)
        val call = TOC_CALL.find(page)?.groupValues ?: return emptyList()
        val novelId = call.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: DIGITS.find(book.remoteId)?.value
            ?: return emptyList()
        val marker = call.getOrNull(2) ?: return emptyList()

        val payload = runCatching {
            JSONObject(formPost(url = "${config.site}/ajax", referer = book.url, params = listOf(
                "post" to marker, "id" to novelId, "action" to "series_toc")))
        }.getOrNull() ?: return emptyList()

        val entries = payload.optJSONArray("data") ?: return emptyList()
        return (0 until entries.length()).mapNotNull { i ->
            val entry = entries.getJSONObject(i)
            val url = entry.optString("url")
            if (url.isEmpty()) return@mapNotNull null
            OnlineChapter(index = i, title = entry.optString("title").ifBlank { "Chapter" }, url = absolute(url))
        }.asReversed().mapIndexed { index, chapter -> chapter.copy(index = index) }
    }

    override suspend fun fetchChapterText(url: String): String {
        val body = requestChapter(url, freshNonceRequired = false)
        if (body.isBlank()) return ""
        // Strip class tokens, then undo the unicode shift applied to the text.
        val html = CLS_TOKEN.replace(body, "").map { ch ->
            val decoded = ch.code - if (ch.code > 12123) 12027 else 12033
            if (decoded in 32..126) decoded.toChar() else ch
        }.joinToString("")
        val fragment = Jsoup.parseBodyFragment(html)
        fragment.select("span").filter { span ->
            val text = span.text().lowercase()
            text.contains("storyseedling") || text.contains("story seedling")
        }.forEach { it.text("") }
        return fragment.body().readableText()
    }

    /** The chapter endpoint validates an anti-bot nonce minted on its own page. */
    private suspend fun requestChapter(url: String, freshNonceRequired: Boolean): String {
        if (nonce == null || freshNonceRequired) {
            nonce = NONCE_CALL.find(fetchString("$url/"))
                ?.groupValues?.get(1)
                ?: return ""
        }
        val response = Jsoup.connect("$url/content")
            .method(Connection.Method.POST)
            .userAgent(BROWSER_UA)
            .referrer("$url/")
            .header("X-Nonce", nonce ?: return "")
            .header("Content-Type", "application/json")
            .requestBody("""{"captcha_response": ""}""")
            .ignoreContentType(true)
            .execute()
            .body()
            .orEmpty()

        if (response.trimStart().startsWith("{")) {
            val json = runCatching { JSONObject(response) }.getOrNull() ?: return ""
            if (!json.optBoolean("success", true)) {
                if (json.optString("message") == "Invalid security" && !freshNonceRequired) {
                    nonce = null
                    return requestChapter(url, freshNonceRequired = true)
                }
                return "" // Turnstile or hard refusal; nothing we can do without a browser.
            }
        }
        return response
    }

    private fun browse(searchTerm: String): List<OnlineBook> {
        val marker = BROWSE_CALL.find(fetchString("${config.site}/browse"))
            ?.groupValues?.get(1) ?: return emptyList()
        val payload = runCatching {
            JSONObject(
                formPost(
                    url = "${config.site}/ajax",
                    referer = "${config.site}/browse",
                    params = listOf(
                        "search" to searchTerm,
                        "orderBy" to "recent",
                        "curpage" to "1",
                        "post" to marker,
                        "action" to "fetch_browse"
                    )
                )
            )
        }.getOrNull() ?: return emptyList()

        val posts = payload.optJSONObject("data")?.optJSONArray("posts") ?: return emptyList()
        return (0 until posts.length()).mapNotNull { i ->
            val post = posts.getJSONObject(i)
            book(
                title = post.optString("title"),
                url = post.optString("permalink").removePrefix(config.site),
                coverUrl = post.optString("thumbnail").takeIf { it.isNotBlank() }
            )
        }
    }

    /** POSTs [params] as a form and returns the response body itself, not a URL. */
    private fun formPost(url: String, referer: String, params: List<Pair<String, String>>): String =
        fetchString(url, referer = referer, postBody = params.joinToString("&") { (k, v) -> "${encode(k)}=${encode(v)}" })

    private companion object {
        const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
        val BROWSE_CALL = Regex("""browse\('([^']*)'\)""")
        val TOC_CALL = Regex("""toc\('([^']*)',\s*'([^']*)'\)""")
        val NONCE_CALL = Regex("""loadChapter\('[^']*',\s*'([^']*)'\)""")
        val DIGITS = Regex("""\d+""")
        val CLS_TOKEN = Regex("""cls[a-f0-9]+""")
    }
}
