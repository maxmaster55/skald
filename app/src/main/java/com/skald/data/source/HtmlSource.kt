/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.source

import com.skald.core.log.logW
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

private const val TAG = "HtmlSource"

/** Device-style mobile UA; sites score it as a normal phone browser, not a bot. */
private const val DEFAULT_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"
// Tight enough that one bad request cannot eat the importer's 30s chapter budget.
private const val CONNECT_TIMEOUT_MS = 10_000
private const val READ_TIMEOUT_MS = 15_000
/** Single soft retry for statuses that usually clear on their own (403/429/503). */
private const val RETRY_DELAY_MS = 800L

/**
 * LNReader's proven default header set, sent on every request: minimal but
 * browser-shaped, which combined with a device UA passes most WAF scoring.
 * Deliberately no Accept-Encoding — HttpURLConnection then negotiates gzip
 * itself and decompresses transparently, while a hand-set value would hand us
 * compressed bytes nobody unwraps.
 */
private val DEFAULT_HEADERS: Map<String, String> = linkedMapOf(
    "Connection" to "keep-alive",
    "Accept" to "*/*",
    "Accept-Language" to "*",
    "Sec-Fetch-Mode" to "cors",
    "Cache-Control" to "max-age=0",
)
private const val MAX_BYTES = 16L * 1024L * 1024L
private const val BUFFER_SIZE = 8 * 1024

/** Identity of one site served by a multi-site template, as LNReader stores it. */
data class SiteConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val lang: String = "English",
    /** Template-specific switches (`useNewChapterEndpoint`, `reverseChapters`, `userAgent`, …). */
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

    /**
     * User-Agent on every request: the source's `userAgent` option, else the
     * device-style default. Override per subclass when a site gates its markup
     * on a desktop browser — Webnovel serves different HTML to phone UAs.
     */
    protected open val httpUserAgent: String
        get() = config.opt("userAgent")?.takeIf { it.isNotBlank() } ?: DEFAULT_USER_AGENT

    /** Books on the catalog front page (or its "latest" listing). */
    protected abstract suspend fun fetchPopular(): List<OnlineBook>

    protected abstract suspend fun fetchSearch(query: String): List<OnlineBook>

    protected abstract suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter>

    /** Plain text of one chapter page. */
    protected abstract suspend fun fetchChapterText(url: String): String

    final override suspend fun search(query: String): Result<List<OnlineBook>> = runCatchingSuspend {
        withContext(Dispatchers.IO) { fetchSearch(query.trim()) }
    }

    final override suspend fun popular(): Result<List<OnlineBook>> = runCatchingSuspend {
        withContext(Dispatchers.IO) { fetchPopular() }
    }

    override suspend fun searchByTopic(topic: String): List<OnlineBook> =
        withContext(Dispatchers.IO) { fetchSearch(topic.trim()) }

    final override suspend fun chapters(book: OnlineBook): Result<List<OnlineChapter>> = runCatchingSuspend {
        withContext(Dispatchers.IO) { fetchChapters(book) }
    }

    /**
     * One chapter, one page — LNReader's parseChapter shape. Every scraped
     * site publishes a chapter as its own URL, and [fetchChapterText] already
     * knows how to read exactly that page; the [OnlineSource] default would
     * instead assemble the whole novel (thousands of sequential requests) to
     * show a single chapter, which reads to the user as "loads forever".
     */
    override suspend fun chapterContent(book: OnlineBook, chapter: OnlineChapter): Result<String> =
        runCatchingSuspend {
            withContext(Dispatchers.IO) {
                val url = chapter.url
                    ?: throw IOException("Chapter [${chapter.title}] has no page URL on [${config.name}].")
                fetchChapterText(url).ifBlank {
                    throw IOException("Chapter [${chapter.title}] on [${config.name}] had no readable text.")
                }
            }
        }.onFailure { e ->
            if (e !is kotlinx.coroutines.CancellationException) {
                logW(TAG, "Chapter [${chapter.title}] of [${book.title}]: ${e.message}")
            }
        }

    /**
     * Whole novel as one text: every chapter fetched in order and joined under
     * its own heading, which is what the importer turns into a library book.
     */
    final override suspend fun textOf(book: OnlineBook): Result<String> = runCatchingSuspend {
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
                    // A cancelled download must surface as cancellation, not as
                    // a failed book — runCatching below would otherwise turn it
                    // into a Result and mask the real reason we stopped.
                    if (e is kotlinx.coroutines.CancellationException) throw e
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

    /**
     * [runCatching] for suspend work. Plain runCatching also catches
     * CancellationException, so a cancelled or timed-out request would turn
     * into a Result.failure and the caller's coroutine would keep running.
     */
    private inline fun <T> runCatchingSuspend(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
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
        parseHtml(url, referer, postBody = null)

    protected fun post(url: String, form: Map<String, String>, referer: String? = null): Document {
        val body = form.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
        return parseHtml(url, referer, postBody = body)
    }

    protected fun fetchString(
        url: String,
        referer: String? = null,
        postBody: String? = null
    ): String = decode(fetchResult(url, referer, postBody))

    // --- network plumbing -------------------------------------------------------

    /**
     * Byte-stream parsing lets Jsoup apply the declared charset — the
     * Content-Type value when present, else the document's own <meta>/<BOM>
     * hints — instead of forcing UTF-8. Several CJK sources publish gbk or
     * shift-jis and turn to mojibake under a naive UTF-8 decode.
     */
    private fun parseHtml(url: String, referer: String?, postBody: String?): Document {
        val response = fetchResult(url, referer, postBody)
        val document = Jsoup.parse(ByteArrayInputStream(response.body), response.headerCharset, url)
        requireHumanPage(document.title())
        return document
    }

    private fun decode(response: FetchResponse): String {
        val charset = response.headerCharset?.let(Charset::forName) ?: Charsets.UTF_8
        val text = String(response.body, charset)
        // fetchString() callers skip Jsoup, so screen the raw head for a
        // challenge <title>. The bounded scan keeps multi-megabyte bodies cheap.
        CHALLENGE_TITLE_REGEX.find(text.take(TITLE_SCAN_CHARS))?.groupValues?.get(1)?.let { candidate ->
            requireHumanPage(candidate)
        }
        return text
    }

    /**
     * LNReader's core trick: challenge interstitials announce themselves in
     * <title> ("Just a moment...", "Bot Verification", …). Screaming about it
     * here beats debugging empty parses downstream.
     */
    private fun requireHumanPage(rawTitle: String) {
        val title = rawTitle.trim().lowercase()
        if (BOT_TITLE_MARKERS.any(title::contains)) {
            throw IOException("${config.name} blocked the request with a bot check - pick another catalog or retry.")
        }
    }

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

    private fun fetchResult(url: String, referer: String?, postBody: String?): FetchResponse {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw IOException("Unsupported URL [$url].")
        }
        repeat(MAX_ATTEMPTS) { attempt ->
            var connection: HttpURLConnection? = null
            try {
                connection = openConnection(url, referer, postBody)
                val code = connection.responseCode
                if (code in RETRIABLE_STATUSES && attempt < MAX_ATTEMPTS - 1) {
                    // Bot walls (403/503) and rate limits (429) often clear
                    // within a beat, so retry once; every other status fails
                    // fast — hammering hard errors only burns the chapter budget.
                    Thread.sleep(RETRY_DELAY_MS) // blocking IO thread by contract
                    return@repeat
                }
                if (code !in 200..299) throw IOException("Request to [$url] failed with HTTP $code.")
                val body = connection.inputStream.use { input ->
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
                assertSameSite(url, connection.url)
                return FetchResponse(body, connection.contentType)
            } finally {
                connection?.disconnect()
            }
        }
        // Unreachable: the last attempt always falls through to the HTTP error.
        throw IOException("Request to [$url] failed after $MAX_ATTEMPTS attempts.")
    }

    private fun openConnection(url: String, referer: String?, postBody: String?): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            DEFAULT_HEADERS.forEach { (name, value) -> setRequestProperty(name, value) }
            setRequestProperty("User-Agent", httpUserAgent)
            referer?.let { setRequestProperty("Referer", it) }
            if (postBody == null) {
                requestMethod = "GET"
            } else {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                // admin-ajax style endpoints ignore posts without this.
                setRequestProperty("X-Requested-With", "XMLHttpRequest")
                outputStream.use { it.write(postBody.toByteArray(Charsets.UTF_8)) }
            }
        }

    /**
     * A silent bounce to another host is how parked domains and bot walls
     * introduce themselves; LNReader treats any host change as suspicious.
     * "www." shuffling is cosmetic, so normalize it away first.
     */
    private fun assertSameSite(requestedUrl: String, finalUrl: URL) {
        val wanted = hostKey(URL(requestedUrl))
        val landed = hostKey(finalUrl)
        if (wanted != landed) {
            throw IOException(
                "${config.name} redirected [$wanted] to [$landed] - likely a bot check or domain move; pick another catalog or retry."
            )
        }
    }

    private fun hostKey(url: URL): String = url.host.lowercase().removePrefix("www.")

    private companion object {
        /** Whole-novel downloads stop here; nothing legitimate on these sites is longer. */
        const val MAX_CHAPTERS = 2000
        val IMAGE_ATTRS = listOf("data-lazy-src", "data-src", "data-original", "src", "data-lazy-srcset", "srcset")

        /** One retry, only for statuses that typically clear without intervention. */
        const val MAX_ATTEMPTS = 2
        val RETRIABLE_STATUSES = setOf(403, 429, 503)

        /** Lowercased <title> fragments that mark challenge pages (Cloudflare et al). */
        val BOT_TITLE_MARKERS = listOf(
            "bot verification",
            "you are being redirected",
            "just a moment",
            "un instant",
            "redirecting...",
            "attention required",
        )
        val CHALLENGE_TITLE_REGEX =
            Regex(
                "<title[^>]*>(.*?)</title>",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )

        /** Challenge titles live in the <head>; capping the scan bounds the cost. */
        const val TITLE_SCAN_CHARS = 65_536
    }
}

/** Raw response body plus everything needed to decode it correctly. */
private class FetchResponse(val body: ByteArray, contentType: String?) {
    /**
     * Charset from Content-Type, validated against the JVM. Null makes Jsoup
     * sniff the document's own declarations and fall back to UTF-8.
     */
    val headerCharset: String? = contentType
        ?.substringAfter("charset=", missingDelimiterValue = "")
        ?.substringBefore(';')
        ?.trim(' ', '"')
        ?.takeIf { it.isNotEmpty() && runCatching { Charset.forName(it) }.isSuccess }
}
