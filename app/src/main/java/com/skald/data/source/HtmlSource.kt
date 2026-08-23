/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.source

import com.skald.core.log.logW
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

private const val TAG = "HtmlSource"

private const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 25_000
private const val MAX_BYTES = 16L * 1024L * 1024L
private const val BUFFER_SIZE = 8 * 1024

/** Identity of one site served by a multi-site template, as LNReader stores it. */
data class SiteConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val lang: String = "English",
    /** Template-specific switches (`useNewChapterEndpoint`, `reverseChapters`, …). */
    val options: Map<String, String> = emptyMap()
) {
    val site: String get() = baseUrl.trimEnd('/')
    fun flag(key: String): Boolean = options[key] == "true"
    fun opt(key: String): String? = options[key]
}

/**
 * Base for every scraped web catalog: shared HTTP, Jsoup parsing and the
 * whole-book assembly that [OnlineSource.textOf] needs.
 *
 * Subclasses port one LNReader plugin (or one multi-site template) and only
 * implement the parts that differ per site. Failures are wrapped by the public
 * [OnlineSource] entry points, never thrown past them.
 */
abstract class HtmlSource(protected val config: SiteConfig) : OnlineSource {

    override val id: String get() = config.id
    override val name: String get() = config.name

    /** Language the site publishes in, shown in the source picker. */
    val siteLanguage: String get() = config.lang

    /** Books on the catalog front page (or its "latest" listing). */
    protected abstract suspend fun fetchPopular(): List<OnlineBook>

    protected abstract suspend fun fetchSearch(query: String): List<OnlineBook>

    protected abstract suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter>

    /** Plain text of one chapter page. */
    protected abstract suspend fun fetchChapterText(url: String): String

    final override suspend fun search(query: String): Result<List<OnlineBook>> = runCatching {
        withContext(Dispatchers.IO) { fetchSearch(query.trim()) }
    }

    final override suspend fun popular(): Result<List<OnlineBook>> = runCatching {
        withContext(Dispatchers.IO) { fetchPopular() }
    }

    override suspend fun searchByTopic(topic: String): List<OnlineBook> =
        withContext(Dispatchers.IO) { fetchSearch(topic.trim()) }

    final override suspend fun chapters(book: OnlineBook): Result<List<OnlineChapter>> = runCatching {
        withContext(Dispatchers.IO) { fetchChapters(book) }
    }

    /**
     * Whole novel as one text: every chapter fetched in order and joined under
     * its own heading, which is what the importer turns into a library book.
     */
    final override suspend fun textOf(book: OnlineBook): Result<String> = runCatching {
        withContext(Dispatchers.IO) {
            val chapters = fetchChapters(book)
            if (chapters.isEmpty()) throw IOException("No chapters found for [${book.title}].")
            // ponytail: sequential fetch, one chapter at a time. Parallelise per
            // host only if whole-novel downloads turn out too slow to sit through.
            val text = StringBuilder()
            for (chapter in chapters.take(MAX_CHAPTERS)) {
                // Nothing inside this loop suspends — the fetch is blocking IO —
                // so without an explicit check a cancelled download would keep
                // hammering the site for every remaining chapter.
                currentCoroutineContext().ensureActive()
                val url = chapter.url ?: continue
                val body = try {
                    fetchChapterText(url)
                } catch (e: Exception) {
                    logW(TAG, "Chapter [${chapter.title}] of [${book.title}] failed: ${e.message}")
                    continue
                }
                if (body.isBlank()) continue
                text.append(chapter.title).append("\n\n").append(body).append("\n\n")
            }
            text.toString().trim()
                .also { if (it.isEmpty()) throw IOException("No readable text in [${book.title}].") }
        }
    }

    // --- helpers for subclasses -------------------------------------------------

    /** [path] resolved against the site root; absolute URLs pass through. */
    protected fun absolute(path: String): String = when {
        path.startsWith("http://") || path.startsWith("https://") -> path
        path.startsWith("//") -> "https:$path"
        path.startsWith("/") -> config.site + path
        else -> "${config.site}/$path"
    }

    protected fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    protected fun document(url: String, referer: String? = null): Document =
        Jsoup.parse(fetchString(url, referer = referer), url)

    protected fun post(url: String, form: Map<String, String>, referer: String? = null): Document {
        val body = form.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
        return Jsoup.parse(fetchString(url, referer = referer, postBody = body), url)
    }

    protected fun fetchString(
        url: String,
        referer: String? = null,
        postBody: String? = null
    ): String = String(fetchBytes(url, referer, postBody), Charsets.UTF_8)

    /** First non-blank of the lazy-loading image attributes sites actually use. */
    protected fun Element?.imageUrl(): String? {
        val img = this ?: return null
        return IMAGE_ATTRS.asSequence()
            .map { img.attr(it).trim() }
            .firstOrNull { it.isNotEmpty() }
            ?.substringBefore(' ')
            ?.let { absolute(it) }
    }

    /** Readable text of a content container, with block tags kept as line breaks. */
    protected fun Element?.readableText(): String {
        val element = this ?: return ""
        element.select("script, style, noscript, iframe, ins, .code-block, .adsbygoogle").remove()
        element.select("br").after("\n")
        element.select("p, div, h1, h2, h3, h4, h5, h6, li").after("\n\n")
        return element.wholeText()
            .replace(Regex("[ \\t\\u00a0]+"), " ")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    protected fun book(
        title: String,
        url: String,
        coverUrl: String? = null,
        author: String = "Unknown author"
    ): OnlineBook? {
        val name = title.trim().ifBlank { return null }
        val link = url.trim().ifBlank { return null }
        return OnlineBook(
            sourceId = config.id,
            remoteId = link,
            title = name,
            author = author.trim().ifBlank { "Unknown author" },
            coverUrl = coverUrl,
            url = absolute(link)
        )
    }

    private fun fetchBytes(url: String, referer: String?, postBody: String?): ByteArray {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw IOException("Unsupported URL [$url].")
        }
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json,*/*")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                referer?.let { setRequestProperty("Referer", it) }
                if (postBody != null) {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    setRequestProperty("X-Requested-With", "XMLHttpRequest")
                    outputStream.use { it.write(postBody.toByteArray(Charsets.UTF_8)) }
                } else {
                    requestMethod = "GET"
                }
            }
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("Request to [$url] failed with HTTP $code.")
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_BYTES) throw IOException("Response from [$url] exceeds ${MAX_BYTES}B.")
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }
        } finally {
            connection?.disconnect()
        }
    }

    private companion object {
        /** Whole-novel downloads stop here; nothing legitimate on these sites is longer. */
        const val MAX_CHAPTERS = 2000
        val IMAGE_ATTRS = listOf("data-lazy-src", "data-src", "data-original", "src", "data-lazy-srcset", "srcset")
    }
}
