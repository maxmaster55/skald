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
    /** The wiki's own relevance order, used as a tie-break. */
    val rank: Int
)

/** A Wikipedia-family wiki the image search can ask. */
enum class WikiLang(val code: String, val apiUrl: String) {
    EN("en", "https://en.wikipedia.org/w/api.php"),
    KO("ko", "https://ko.wikipedia.org/w/api.php"),
    ZH("zh", "https://zh.wikipedia.org/w/api.php"),
    JA("ja", "https://ja.wikipedia.org/w/api.php");

    val sourceName: String get() = "Wikipedia ($code)"
}

/** The single HTTP GET the search needs, swapped for a fake in unit tests. */
internal fun interface HttpFetcher {
    fun get(url: String): String
}

internal class HttpUrlFetcher : HttpFetcher {
    override fun get(url: String): String {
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
        const val TIMEOUT_MS = 12_000
        const val USER_AGENT =
            "Skald/1.8 (Android eBook reader; character illustration lookup)"
    }
}

/**
 * Finds a representative picture for a character on Wikipedia.
 *
 * Wikipedia-family wikis rather than an image search engine, deliberately: the
 * MediaWiki search API is documented, needs no key, its terms permit this, and a
 * page actually named after the character is far more likely to show them than a
 * general image search result, which would return more pictures and far fewer
 * *correct* ones — and scraping one would breach its terms.
 *
 * One request per character per matching wiki, and only for characters the
 * pipeline already judged important. Which wikis are asked depends on the query's
 * script: an English novel asks English Wikipedia, while a Korean, Chinese or
 * Japanese novel also asks that language's Wikipedia, because that is where such
 * a character's portrait would live if it has one. Nothing is downloaded here:
 * the result is a URL, and Coil fetches and caches the bytes if and when the
 * picture is actually displayed.
 *
 * Honesty about coverage: no public key-free API has portraits for the
 * characters of an arbitrary novel. Classic literary characters, and characters
 * from works with a film or television adaptation, are well covered; the cast of
 * a mid-list novel, Korean or Chinese web novel or xianxia serial is not, and
 * that is a property of what the sources hold, not of this search. The pipeline
 * therefore treats "no picture anywhere" as a normal outcome (ImageStatus.NONE),
 * and the UI degrades to a monogram rather than an empty hole.
 */
@Singleton
class CharacterImageSearch constructor(
    private val application: Application? = null
) {

    private val json = Json { ignoreUnknownKeys = true }
    private var fetcher: HttpFetcher = HttpUrlFetcher()
    private var onlineCheck: () -> Boolean = { application?.let(::hasInternet) == true }

    /** Unit-test entry point: fake transport, no Android state touched. */
    internal constructor(fetcher: HttpFetcher, online: Boolean) : this() {
        this.fetcher = fetcher
        this.onlineCheck = { online }
    }

    /** False when the device has no usable connection, so the stage can wait. */
    fun isOnline(): Boolean = onlineCheck()

    private fun hasInternet(application: Application): Boolean {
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

    /**
     * The wikis worth asking for this query, matching its script.
     *
     * A Korean query has nothing to gain from English Wikipedia, so the script
     * wiki comes first and English is dropped entirely for a script-only query
     * rather than spent on a request that returns unrelated pages. Romanised
     * names have no script to pin them down and get English only — the local
     * wiki stores such characters under their own script, so a romanised search
     * there would miss them anyway.
     */
    internal fun wikisFor(query: String): List<WikiLang> {
        val byScript = buildList {
            if (query.any(::isHangul)) add(WikiLang.KO)
            if (query.any(::isHan)) add(WikiLang.ZH)
            if (query.any(::isKana)) add(WikiLang.JA)
        }
        val hasLatin = query.any { it in 'a'..'z' || it in 'A'..'Z' || it.isDigit() }
        return if (hasLatin || byScript.isEmpty()) byScript + WikiLang.EN else byScript
    }

    /**
     * Ordered chain over the wikis that match the query's script. Every source
     * speaks the same pageimages dialect; the union is ranked once by the caller,
     * so a page actually named after the character beats junk from any wiki.
     *
     * A network failure on *one* wiki does not lose the others' results — that
     * would let one country's outage rob every character of a portrait. Only
     * when every source failed is there nothing to rank.
     */
    suspend fun find(characterName: String, bookTitle: String, author: String): Result<List<ImageCandidate>> {
        val query = buildQuery(characterName, bookTitle, author)
        if (query.isBlank()) return Result.success(emptyList())

        val wikis = wikisFor(query)
        var sawFailure = false
        val candidates = mutableListOf<ImageCandidate>()
        for (wiki in wikis) {
            val result = search(query, wiki)
            if (result.isSuccess) {
                candidates += result.getOrThrow()
            } else {
                sawFailure = true
            }
        }
        return if (candidates.isEmpty() && sawFailure) {
            Result.failure(IllegalStateException("all ${wikis.size} wikis failed"))
        } else {
            Result.success(candidates)
        }
    }

    suspend fun search(query: String, wiki: WikiLang = WikiLang.EN): Result<List<ImageCandidate>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encoded = URLEncoder.encode(query, "UTF-8")
                // generator=search plus prop=pageimages gets titles and their
                // lead images in a single round trip.
                val body = fetcher.get(
                    "${wiki.apiUrl}?action=query&format=json&generator=search" +
                        "&gsrsearch=$encoded&gsrlimit=$MAX_RESULTS" +
                        "&prop=pageimages&piprop=thumbnail|original&pithumbsize=$THUMB_SIZE"
                )
                parse(body, wiki)
            }
        }

    internal fun parse(body: String, wiki: WikiLang): List<ImageCandidate> {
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
                // Wikimedia tags API-served file URLs with utm_ tracking params;
                // they are noise in the database and the stored URL should not
                // depend on the response format, so they are stripped.
                imageUrl = stripUtm(imageUrl),
                thumbnailUrl = thumbnail?.get("source")?.jsonPrimitive?.content?.let(::stripUtm),
                sourceUrl = "https://${wiki.code}.wikipedia.org/wiki/" +
                    URLEncoder.encode(title.replace(' ', '_'), "UTF-8"),
                sourceName = wiki.sourceName,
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
     * the wiki's own ordering breaks ties.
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

    private fun stripUtm(url: String): String {
        val queryStart = url.indexOf('?')
        if (queryStart < 0) return url
        val kept = url.substring(queryStart + 1).split('&')
            .filterNot { it.startsWith("utm_", ignoreCase = true) }
        return if (kept.isEmpty()) {
            url.substring(0, queryStart)
        } else {
            url.substring(0, queryStart + 1) + kept.joinToString("&")
        }
    }

    private fun isHangul(c: Char): Boolean =
        c in '\uAC00'..'\uD7A3' || c in '\u1100'..'\u11FF' ||
            c in '\u3130'..'\u318F' || c in '\uA960'..'\uA97F' || c in '\uD7B0'..'\uD7FF'

    private fun isHan(c: Char): Boolean =
        c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF' || c in '\uF900'..'\uFAFF'

    private fun isKana(c: Char): Boolean = c in '\u3040'..'\u30FF'

    private companion object {
        const val MAX_RESULTS = 5
        const val THUMB_SIZE = 400

        /** Below this a "picture" is an icon, a flag or a logo. */
        const val MIN_DIMENSION = 120
    }
}