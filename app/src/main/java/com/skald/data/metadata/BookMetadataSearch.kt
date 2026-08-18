/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.metadata

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.skald.core.log.logD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/** A book the lookup found, before ranking. */
data class BookCandidate(
    /** Open Library work key, e.g. "/works/OL45804W" — used to fetch the blurb. */
    val workKey: String,
    val title: String,
    val authors: List<String>,
    val firstPublishYear: Int?,
    val coverId: Long?
) {
    val author: String get() = authors.firstOrNull().orEmpty()

    /** Large cover, or null when the record has no artwork. */
    val coverUrl: String?
        get() = coverId?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg" }

    val sourceUrl: String get() = "https://openlibrary.org$workKey"
}

/**
 * Looks a book up on Open Library to fill in a cover and a blurb.
 *
 * Open Library rather than a bookseller's API: it is a documented public
 * endpoint with no key, no quota to sign up for, and terms that permit this;
 * its cover CDN is the point of the project. A scraped retail page would be both
 * a terms breach and far more fragile.
 *
 * Two requests per book at most — a search, then the work record for the
 * description — and only for books that are actually missing something.
 */
@Singleton
class BookMetadataSearch @Inject constructor(
    private val application: Application
) {

    private val json = Json { ignoreUnknownKeys = true }

    fun isOnline(): Boolean {
        val manager = application.getSystemService(ConnectivityManager::class.java)
            ?: return false
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    suspend fun search(title: String, author: String): Result<List<BookCandidate>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val query = buildString {
                    append("title=").append(URLEncoder.encode(title.trim(), "UTF-8"))
                    if (author.isNotBlank()) {
                        append("&author=").append(URLEncoder.encode(author.trim(), "UTF-8"))
                    }
                }
                val body = get(
                    "$HOST/search.json?$query&limit=$MAX_RESULTS" +
                        "&fields=key,title,author_name,first_publish_year,cover_i"
                )
                json.parseToJsonElement(body).jsonObject["docs"]?.jsonArray.orEmpty()
                    .mapNotNull { element ->
                        val doc = element.jsonObject
                        BookCandidate(
                            workKey = doc["key"]?.jsonPrimitive?.content ?: return@mapNotNull null,
                            title = doc["title"]?.jsonPrimitive?.content ?: return@mapNotNull null,
                            authors = doc["author_name"]?.jsonArray
                                ?.map { it.jsonPrimitive.content }.orEmpty(),
                            firstPublishYear = doc["first_publish_year"]
                                ?.jsonPrimitive?.content?.toIntOrNull(),
                            coverId = doc["cover_i"]?.jsonPrimitive?.content?.toLongOrNull()
                        )
                    }
            }
        }

    /**
     * The blurb for a work.
     *
     * Open Library stores `description` as either a bare string or an object with
     * a `value`, depending on the record's age, so both shapes are handled rather
     * than assuming the modern one.
     */
    suspend fun description(workKey: String): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val body = get("$HOST$workKey.json")
            val description = json.parseToJsonElement(body).jsonObject["description"]
            when {
                description == null -> null
                description is kotlinx.serialization.json.JsonPrimitive ->
                    description.content.cleanBlurb()
                else -> description.jsonObject["value"]?.jsonPrimitive?.content?.cleanBlurb()
            }
        }
    }

    fun rank(candidates: List<BookCandidate>, title: String, author: String): List<BookCandidate> =
        rankCandidates(candidates, title, author)

    /** Downloads a cover. The one thing here worth keeping on disk. */
    suspend fun fetchCover(url: String): Result<Bitmap> = withContext(Dispatchers.IO) {
        runCatching {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
            }
            try {
                if (connection.responseCode !in 200..299) {
                    throw IllegalStateException("HTTP ${connection.responseCode}")
                }
                connection.inputStream.use { input ->
                    BitmapFactory.decodeStream(input)
                        ?: throw IllegalStateException("cover was not an image")
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun get(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
                .also { logD(TAG, "fetched ${it.length} bytes") }
        } finally {
            connection.disconnect()
        }
    }

    /** Open Library blurbs often carry a trailing source credit; drop it. */
    private fun String.cleanBlurb(): String =
        substringBefore("----").substringBefore("([source]").trim()

    private companion object {
        const val TAG = "BookMetadata"
        const val HOST = "https://openlibrary.org"
        const val TIMEOUT_MS = 12_000
        const val MAX_RESULTS = 5

        const val USER_AGENT = "Skald/1.8 (Android eBook reader; book metadata lookup)"
    }
}

/**
 * Rank candidates against what the file already claims.
 *
 * An exact title match with the right author is worth far more than a fuzzy one
 * with a cover: putting the wrong book's artwork on someone's library is more
 * annoying than leaving it blank, so a weak match is treated as no match at all.
 *
 * Top level so it can be exercised without an Android Application.
 */
internal fun rankCandidates(
    candidates: List<BookCandidate>,
    title: String,
    author: String
): List<BookCandidate> = candidates
    .map { candidate -> candidate to scoreCandidate(candidate, title, author) }
    .filter { (_, score) -> score >= MIN_SCORE }
    .sortedByDescending { (_, score) -> score }
    .map { (candidate, _) -> candidate }

private fun scoreCandidate(candidate: BookCandidate, title: String, author: String): Int {
    var score = 0
    val wanted = title.normaliseTitle()
    val found = candidate.title.normaliseTitle()

    when {
        found == wanted -> score += 5
        found.startsWith(wanted) || wanted.startsWith(found) -> score += 3
        found.contains(wanted) || wanted.contains(found) -> score += 1
    }
    if (author.isNotBlank() &&
        candidate.authors.any { it.normaliseTitle().contains(author.normaliseTitle()) }
    ) score += 3
    if (candidate.coverId != null) score += 1
    return score
}

/** Below this the match is a guess, and a wrong cover is worse than none. */
private const val MIN_SCORE = 4

private fun String.normaliseTitle(): String =
    lowercase().replace(NON_ALPHANUMERIC, " ").trim().replace(WHITESPACE_RUN, " ")

private val NON_ALPHANUMERIC = Regex("[^a-z0-9]+")
private val WHITESPACE_RUN = Regex("\\s+")
