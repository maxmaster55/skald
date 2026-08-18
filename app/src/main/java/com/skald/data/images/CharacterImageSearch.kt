/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.images

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.skald.core.log.logD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/** One image the search turned up, before ranking. */
data class ImageCandidate(
    val title: String,
    val imageUrl: String,
    val thumbnailUrl: String?,
    val sourceUrl: String,
    val sourceName: String,
    val width: Int,
    val height: Int,
    /** Wikipedia's own relevance order, used as a tie-break. */
    val rank: Int
)

/**
 * Finds a representative picture for a character on Wikipedia.
 *
 * Wikipedia rather than an image search engine, deliberately: it is a documented
 * public API that needs no key, its terms permit this, and it is genuinely good
 * at exactly this task — literary characters with any cultural footprint have an
 * article with an illustration or a still from an adaptation. A general image
 * search would return more pictures and far fewer *correct* ones, and scraping
 * one would breach its terms.
 *
 * One request per character, and only for characters the pipeline already judged
 * important. Nothing is downloaded here: the result is a URL, and Coil fetches
 * and caches the bytes if and when the picture is actually displayed.
 */
@Singleton
class CharacterImageSearch @Inject constructor(
    private val application: Application
) {

    private val json = Json { ignoreUnknownKeys = true }

    /** False when the device has no usable connection, so the stage can wait. */
    fun isOnline(): Boolean {
        val manager = application.getSystemService(ConnectivityManager::class.java)
            ?: return false
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /**
     * Build the query from the character *and* the book.
     *
     * "Elizabeth Bennet" alone is ambiguous and "Mira" alone is hopeless; adding
     * the novel and its author is what turns a generic name into something with
     * one obvious answer. This is the difference between a portrait of the right
     * character and a stock photo of a stranger.
     */
    fun buildQuery(characterName: String, bookTitle: String, author: String): String =
        listOf(characterName, bookTitle, author)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .trim()

    suspend fun search(query: String): Result<List<ImageCandidate>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encoded = URLEncoder.encode(query, "UTF-8")
                // generator=search plus prop=pageimages gets titles and their
                // lead images in a single round trip.
                val body = get(
                    "$API?action=query&format=json&generator=search" +
                        "&gsrsearch=$encoded&gsrlimit=$MAX_RESULTS" +
                        "&prop=pageimages&piprop=thumbnail|original&pithumbsize=$THUMB_SIZE"
                )
                parse(body)
            }
        }

    private fun parse(body: String): List<ImageCandidate> {
        val pages = json.parseToJsonElement(body)
            .jsonObject["query"]?.jsonObject
            ?.get("pages")?.jsonObject
            ?: return emptyList()

        return pages.entries.mapNotNull { (_, element) ->
            val page = element.jsonObject
            val title = page["title"]?.jsonPrimitive?.content ?: return@mapNotNull null
            // A page with no picture is no use here, however relevant it is.
            val original = page["original"]?.jsonObject
            val thumbnail = page["thumbnail"]?.jsonObject
            val imageUrl = original?.get("source")?.jsonPrimitive?.content
                ?: thumbnail?.get("source")?.jsonPrimitive?.content
                ?: return@mapNotNull null

            ImageCandidate(
                title = title,
                imageUrl = imageUrl,
                thumbnailUrl = thumbnail?.get("source")?.jsonPrimitive?.content,
                sourceUrl = "https://en.wikipedia.org/wiki/" +
                    URLEncoder.encode(title.replace(' ', '_'), "UTF-8"),
                sourceName = "Wikipedia",
                width = original?.get("width")?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                height = original?.get("height")?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                rank = page["index"]?.jsonPrimitive?.content?.toIntOrNull() ?: Int.MAX_VALUE
            )
        }
    }

    /**
     * Rank candidates for one character.
     *
     * Title overlap dominates: a page actually named after the character, or
     * after the novel, is far more likely to show them than a page that merely
     * ranked well. Size is a weak signal used to reject icons and logos, and
     * Wikipedia's own ordering breaks ties.
     */
    fun rank(
        candidates: List<ImageCandidate>,
        characterName: String,
        bookTitle: String
    ): List<ImageCandidate> = candidates
        .filter { it.width == 0 || (it.width >= MIN_DIMENSION && it.height >= MIN_DIMENSION) }
        .sortedWith(
            compareByDescending<ImageCandidate> { candidate ->
                var score = 0
                if (candidate.title.contains(characterName, ignoreCase = true)) score += 3
                if (bookTitle.isNotBlank() &&
                    candidate.title.contains(bookTitle, ignoreCase = true)
                ) score += 2
                // A name that is only part of a longer title ("List of ...")
                // is usually a roundup page rather than a portrait.
                if (candidate.title.startsWith("List of", ignoreCase = true)) score -= 3
                score
            }.thenBy { it.rank }
        )

    private fun get(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            // Wikimedia's policy requires a descriptive agent; anonymous clients
            // are the first thing they throttle.
            setRequestProperty("User-Agent", USER_AGENT)
        }
        return try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
                .also { logD(TAG, "searched, ${it.length} bytes") }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TAG = "CharacterImageSearch"
        const val API = "https://en.wikipedia.org/w/api.php"
        const val TIMEOUT_MS = 12_000
        const val MAX_RESULTS = 5
        const val THUMB_SIZE = 400

        /** Below this a "picture" is an icon, a flag or a logo. */
        const val MIN_DIMENSION = 120

        const val USER_AGENT =
            "Skald/1.8 (Android eBook reader; character illustration lookup)"
    }
}
