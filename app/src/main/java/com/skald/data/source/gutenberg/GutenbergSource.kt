/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.source.gutenberg

import com.skald.core.helpers.cancellableCatching
import com.skald.core.log.logI
import com.skald.core.log.logW
import com.skald.data.source.OnlineSource
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val TAG = "GutenbergSource"

private const val BASE_URL = "https://gutendex.com/books"
private const val PLAIN_TEXT_KEY = "text/plain; charset=utf-8"
private const val COVER_KEY = "image/jpeg"
private const val USER_AGENT = "Mozilla/5.0 (Android; Skald reader)"
private const val CONNECT_TIMEOUT_MS = 10_000
private const val READ_TIMEOUT_MS = 20_000
private const val MAX_TEXT_BYTES = 32L * 1024L * 1024L
private const val BUFFER_SIZE = 8 * 1024

/** Project Gutenberg catalog backed by the Gutendex API. */
@Singleton
class GutenbergSource @Inject constructor() : OnlineSource {

    override val id: String = Companion.ID
    override val name: String = "Project Gutenberg"

    override suspend fun search(query: String): Result<List<OnlineBook>> = cancellableCatching {
        withContext(Dispatchers.IO) {
            fetchCatalog("$BASE_URL?search=${URLEncoder.encode(query.trim(), "UTF-8")}")
        }
    }

    override suspend fun popular(): Result<List<OnlineBook>> = cancellableCatching {
        withContext(Dispatchers.IO) {
            fetchCatalog("$BASE_URL?sort=popular")
        }
    }

    override suspend fun searchByTopic(topic: String): List<OnlineBook> =
        withContext(Dispatchers.IO) {
            fetchCatalog("$BASE_URL?topic=${URLEncoder.encode(topic.trim(), "UTF-8")}&sort=popular")
        }

    override suspend fun chapters(book: OnlineBook): Result<List<OnlineChapter>> =
        Result.success(listOf(OnlineChapter(index = 0, title = book.title, url = book.url)))

    override suspend fun textOf(book: OnlineBook): Result<String> = cancellableCatching {
        withContext(Dispatchers.IO) { fetchText(book.url) }
    }

    private fun fetchCatalog(url: String): List<OnlineBook> {
        val root = JSONObject(fetchBody(url))
        val results = root.getJSONArray("results")
        val books = mutableListOf<OnlineBook>()
        for (i in 0 until results.length()) {
            val entry = results.getJSONObject(i)
            try {
                parseBook(entry)?.let { books += it }
            } catch (e: Exception) {
                logW(TAG, "Skipping malformed Gutendex entry: ${e.message}")
            }
        }
        logI(TAG, "Fetched ${books.size} books from Gutendex.")
        return books
    }

    private fun parseBook(entry: JSONObject): OnlineBook? {
        val formats = entry.getJSONObject("formats")
        val textUrl = plainTextFormat(formats) ?: return null
        if (!textUrl.startsWith("http")) return null

        val authors = entry.optJSONArray("authors")
        val rawName = if (authors != null && authors.length() > 0) {
            authors.getJSONObject(0).optString("name", "")
        } else ""
        val author = rawName.split(", ")
            .takeIf { it.size == 2 }
            ?.joinToString(" ") { part -> part.trim() }
            ?: rawName

        return OnlineBook(
            sourceId = Companion.ID,
            remoteId = entry.getInt("id").toString(),
            title = entry.optString("title", "").ifBlank { "Untitled" },
            author = author.ifBlank { "Unknown author" },
            coverUrl = formats.optString(COVER_KEY, "").takeIf { it.startsWith("http") },
            url = textUrl
        )
    }

    private fun plainTextFormat(formats: JSONObject): String? {
        val exact = formats.optString(PLAIN_TEXT_KEY, "")
        if (exact.isNotBlank()) return exact
        return formats.keys().asSequence()
            .filter { it.startsWith("text/plain") }
            .map { formats.optString(it, "") }
            .firstOrNull { it.isNotBlank() }
    }

    private fun fetchText(url: String): String {
        val bytes = fetchBytes(url, MAX_TEXT_BYTES)
        return bytes.toString(Charsets.UTF_8).trim()
            .also { if (it.isEmpty()) throw IOException("Empty response from [$url].") }
    }

    private fun fetchBody(url: String): String = String(fetchBytes(url, MAX_TEXT_BYTES))

    private fun fetchBytes(url: String, maxBytes: Long): ByteArray {
        var connection: HttpURLConnection? = null
        return try {
            connection = openConnection(url)
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("Request to [$url] failed with HTTP $code.")
            }
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) throw IOException("Response from [$url] exceeds ${maxBytes}B.")
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }
        } finally {
            connection?.disconnect()
        }
    }

    private fun openConnection(url: String): HttpURLConnection {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw IOException("Unsupported URL [$url].")
        }
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", USER_AGENT)
        connection.setRequestProperty("Accept", "application/json,text/plain,*/*")
        return connection
    }

    companion object {
        const val ID = "gutenberg"
    }
}
