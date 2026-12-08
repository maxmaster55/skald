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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jsoup.Jsoup
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/** Source of a metadata candidate. */
enum class MetadataSource {
    OPEN_LIBRARY,
    ANILIST,
    RANOBEDB,
    WEBNOVELDB
}

/**
 * A book candidate from any metadata source, before ranking.
 *
 * Normalised so that ranking logic is source-agnostic.
 */
data class BookCandidate(
    val source: MetadataSource,
    /** Source-specific identifier (Open Library work key or AniList media ID). */
    val sourceId: String,
    val title: String,
    val authors: List<String>,
    val firstPublishYear: Int?,
    /** Direct cover image URL, ready to fetch. */
    val coverUrl: String?,
    /** Human-readable URL for the source record. */
    val sourceUrl: String
) {
    val author: String get() = authors.firstOrNull().orEmpty()
}

/**
 * Looks a book up on multiple metadata sources to fill in a cover and a blurb.
 *
 * Sources (queried in parallel, best candidate wins):
 *   • AniList — covers web novels, light novels, manga, manhua, manhwa (GraphQL, no key)
 *   • Open Library — covers printed editions, traditional books (REST, no key)
 *   • RanobeDB — covers Japanese light novels and their official English editions
 *     (REST, no key, rate limit 60 req/min)
 *   • WebNovelDB — covers Chinese, Korean and Japanese web novels, including
 *     translated editions (WordPress REST search + schema.org JSON-LD pages)
 *
 * All endpoints are public, require no registration, and permit non-commercial use.
 * A descriptive User-Agent is sent so the services can identify our traffic.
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

    /**
     * Searches all sources and returns the single best candidate, or an empty
     * result if no candidate clears the relevance threshold.
     *
     * A wrong cover is worse than no cover, so the threshold is strict: only
     * confident matches are returned.
     */
    suspend fun searchBest(title: String, author: String): Result<BookCandidate?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val allCandidates = gatherInOrder(
                    { searchOpenLibrary(title, author) },
                    { searchAniList(title) }
                )
                rankCandidates(allCandidates, title, author).firstOrNull()
            }
        }

    /**
     * Every cover the sources offer, most likely first, for a human to choose from.
     *
     * Unlike [searchBest] this keeps the near-misses. The automatic path has to
     * reject anything it is not sure of, because a wrong cover applied silently
     * is worse than none; a person looking at a grid of thumbnails is under no
     * such constraint and can spot theirs instantly.
     */
    suspend fun searchCovers(title: String, author: String): Result<List<BookCandidate>> =
        withContext(Dispatchers.IO) {
            runCatching {
                // Providers run in parallel; the cover picker used to wait for the
                // sum of up to 14 sequential requests. Concatenation order is kept
                // (OL, AniList, RanobeDB, WebNovelDB) because ranking ties and the
                // "ranked + rest" order below depend on it.
                val all = gatherInOrder(
                    { searchOpenLibrary(title, author) },
                    { searchAniList(title) },
                    {
                        // RanobeDB search results carry no authors; enrich them from
                        // the detail endpoint so applying a candidate never wipes an
                        // existing author. Bounded by the results limit, so at most
                        // 1 search + 5 detail requests — inside the 60 req/min cap.
                        // Kept sequential within the provider for that cap.
                        searchRanobeDB(title).map { candidate ->
                            candidate.copy(authors = ranobeAuthors(candidate.sourceId))
                        }
                    },
                    { searchWebNovelDB(title) }
                )
                val withArtwork = all.filter { it.coverUrl != null }
                val ranked = rankCandidates(withArtwork, title, author)
                // Ranked ones first, then the rest — a title that scored below the
                // automatic threshold is still worth showing when the alternative
                // is an empty sheet.
                ranked + withArtwork.filterNot { candidate -> candidate in ranked }
            }
        }

    /** Searches Open Library and returns raw candidates (unranked). */
    suspend fun searchOpenLibrary(title: String, author: String): List<BookCandidate> =
        withContext(Dispatchers.IO) {
            runCatching {
                val query = buildString {
                    append("title=").append(URLEncoder.encode(title.trim(), "UTF-8"))
                    if (author.isNotBlank()) {
                        append("&author=").append(URLEncoder.encode(author.trim(), "UTF-8"))
                    }
                }
                val body = get(
                    "$OL_HOST/search.json?$query&limit=$OL_MAX_RESULTS" +
                        "&fields=key,title,author_name,first_publish_year,cover_i"
                )
                json.parseToJsonElement(body).jsonObject["docs"]?.jsonArray.orEmpty()
                    .mapNotNull { element ->
                        val doc = element.jsonObject
                        val workKey = doc["key"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val coverId = doc["cover_i"]?.jsonPrimitive?.content?.toLongOrNull()
                        BookCandidate(
                            source = MetadataSource.OPEN_LIBRARY,
                            sourceId = workKey,
                            title = doc["title"]?.jsonPrimitive?.content ?: return@mapNotNull null,
                            authors = doc["author_name"]?.jsonArray
                                ?.map { it.jsonPrimitive.content }.orEmpty(),
                            firstPublishYear = doc["first_publish_year"]
                                ?.jsonPrimitive?.content?.toIntOrNull(),
                            coverUrl = coverId?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg" },
                            sourceUrl = "https://openlibrary.org$workKey"
                        )
                    }
            }.getOrDefault(emptyList())
        }

    /** Searches AniList (MANGA type, which includes novels) and returns raw candidates. */
    suspend fun searchAniList(title: String): List<BookCandidate> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = aniListPost(
                    query = ANILIST_MEDIA_QUERY,
                    variables = buildJsonObject { put("search", title.trim()) }
                )
                val page = body["data"]?.jsonObject?.get("Page")?.jsonObject
                val mediaList = page?.get("media")?.jsonArray ?: return@runCatching emptyList()

                mediaList.mapNotNull { element ->
                    val media = element.jsonObject
                    val id = media["id"]?.jsonPrimitive?.content?.toIntOrNull() ?: return@mapNotNull null
                    val titleObj = media["title"]?.jsonObject ?: return@mapNotNull null
                    val romaji = titleObj["romaji"]?.jsonPrimitive?.contentOrNull()
                    val english = titleObj["english"]?.jsonPrimitive?.contentOrNull()
                    val nativeTitle = titleObj["native"]?.jsonPrimitive?.contentOrNull()
                    val coverImage = media["coverImage"]?.jsonObject
                    val coverUrl = coverImage?.get("large")?.jsonPrimitive?.contentOrNull()
                    val siteUrl = media["siteUrl"]?.jsonPrimitive?.contentOrNull().orEmpty()

                    val bestTitle = english ?: romaji ?: nativeTitle ?: return@mapNotNull null
                    val authors = media["staff"]?.jsonArray?.mapNotNull { staff ->
                        staff.jsonObject["node"]?.jsonObject?.get("name")?.jsonObject?.get("full")?.jsonPrimitive?.contentOrNull()
                    }.orEmpty()

                    BookCandidate(
                        source = MetadataSource.ANILIST,
                        sourceId = id.toString(),
                        title = bestTitle,
                        authors = authors,
                        firstPublishYear = media["startDate"]?.jsonObject?.get("year")?.jsonPrimitive?.content?.toIntOrNull(),
                        coverUrl = coverUrl,
                        sourceUrl = siteUrl
                    )
                }
            }.getOrDefault(emptyList())
        }

    /**
     * Searches RanobeDB (Japanese light novels) and returns raw candidates.
     *
     * RanobeDB search matches titles only — the community database indexes
     * Japanese light novels and their official English editions, which neither
     * Open Library nor AniList reliably carries. The author is deliberately not
     * part of the query: the API returns nothing when one is appended, so the
     * title alone is the query and authors are filled in from the detail lookup.
     */
    suspend fun searchRanobeDB(title: String): List<BookCandidate> =
        withContext(Dispatchers.IO) {
            runCatching {
                val query = URLEncoder.encode(title.trim(), "UTF-8")
                val body = get(
                    "$RANOBEDB_HOST/books?q=$query&limit=$RANOBEDB_MAX_RESULTS"
                )
                val books = json.parseToJsonElement(body).jsonObject["books"]?.jsonArray.orEmpty()

                books.mapNotNull { element ->
                    val book = element.jsonObject
                    val id = book["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                    val filename = book["image"]?.jsonObject?.get("filename")?.jsonPrimitive?.contentOrNull()
                    val romaji = book["romaji"]?.jsonPrimitive?.contentOrNull()
                    val lang = book["lang"]?.jsonPrimitive?.contentOrNull()
                    val releaseDate = book["c_release_date"]?.jsonPrimitive?.content?.toLongOrNull()

                    // Prefer a readable title: English where available, else
                    // romanised, else the original title.
                    val english = book["title"]?.jsonPrimitive?.contentOrNull()
                    val original = book["title_orig"]?.jsonPrimitive?.contentOrNull()
                    val title = when {
                        lang == "en" && english != null -> english
                        !romaji.isNullOrBlank() -> romaji
                        original != null -> original
                        else -> english
                    } ?: return@mapNotNull null

                    // Search results carry no authors; the author list lives on
                    // the per-book detail endpoint. Authors are filled in by the
                    // caller (searchCovers) via the detail lookup.
                    BookCandidate(
                        source = MetadataSource.RANOBEDB,
                        sourceId = id,
                        title = title,
                        authors = emptyList(),
                        firstPublishYear = releaseDate?.toString()?.take(4)?.toIntOrNull(),
                        coverUrl = filename?.let { "https://images.ranobedb.org/$it" },
                        sourceUrl = "https://ranobedb.org/book/$id"
                    )
                }
            }.getOrDefault(emptyList())
        }

    /**
     * Fetches the English description from RanobeDB for a book.
     *
     * RanobeDB stores `description` as a plain string. The English blurb is used
     * when applying metadata; a Japanese-only record returns null.
     */
    suspend fun ranobeDescription(bookId: String): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val body = get("$RANOBEDB_HOST/book/$bookId")
            json.parseToJsonElement(body).jsonObject["book"]?.jsonObject
                ?.get("description")?.jsonPrimitive?.content?.cleanBlurb()
                ?.takeIf { it.isNotBlank() }
        }
    }

    /**
     * Fetches the author names for a RanobeDB book from the detail endpoint.
     */
    suspend fun ranobeAuthors(bookId: String): List<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = get("$RANOBEDB_HOST/book/$bookId")
                val book = json.parseToJsonElement(body).jsonObject["book"]?.jsonObject ?: return@runCatching emptyList()
                book["editions"]?.jsonArray.orEmpty()
                    .mapNotNull { edition -> edition.jsonObject["staff"]?.jsonArray }
                    .flatten()
                    .mapNotNull { staff -> staff.jsonObject }
                    .filter { it["role_type"]?.jsonPrimitive?.content == "author" }
                    .mapNotNull { author -> author["romaji"]?.jsonPrimitive?.contentOrNull() ?: author["name"]?.jsonPrimitive?.contentOrNull() }
                    .distinct()
            }.getOrDefault(emptyList())
        }

    /**
     * Searches WebNovelDB (CN/KR/JP web novels and their translations) and returns
     * raw candidates.
     *
     * WebNovelDB indexes exactly the translated Asian web fiction that Open Library
     * and AniList miss — Chinese, Korean and Japanese novels. Search runs through
     * the site's WordPress REST API; full metadata (authors, cover, year, blurb)
     * is embedded as schema.org JSON-LD on each novel's page, which [webNovelDBBook]
     * parses.
     */
    suspend fun searchWebNovelDB(title: String): List<BookCandidate> =
        withContext(Dispatchers.IO) {
            runCatching {
                val query = URLEncoder.encode(title.trim(), "UTF-8")
                val body = get(
                    "$WEBNOVELDB_HOST/wp-json/wp/v2/search?search=$query&per_page=$WEBNOVELDB_MAX_RESULTS"
                )
                json.parseToJsonElement(body).jsonArray
                    .mapNotNull { hit -> hit.jsonObject }
                    .filter { it["subtype"]?.jsonPrimitive?.content == "series" }
                    .mapNotNull { hit ->
                        val url = hit["url"]?.jsonPrimitive?.contentOrNull() ?: return@mapNotNull null
                        val book = webNovelDBBook(url) ?: return@mapNotNull null
                        val title = book["name"]?.jsonPrimitive?.contentOrNull()
                            ?: hit["title"]?.jsonPrimitive?.contentOrNull()
                            ?: return@mapNotNull null
                        BookCandidate(
                            source = MetadataSource.WEBNOVELDB,
                            sourceId = url,
                            title = title,
                            authors = webNovelDBAuthors(book),
                            firstPublishYear = book["datePublished"]?.jsonPrimitive?.content?.toIntOrNull(),
                            coverUrl = book["image"]?.jsonPrimitive?.contentOrNull(),
                            sourceUrl = url
                        )
                    }
            }.getOrDefault(emptyList())
        }

    /**
     * Fetches the blurb from a WebNovelDB novel page.
     *
     * The site embeds a schema.org Book record with an English `description`;
     * a page without one returns null.
     */
    suspend fun webNovelDBDescription(url: String): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            webNovelDBBook(url)?.get("description")?.jsonPrimitive?.content
                ?.cleanBlurb()?.takeIf { it.isNotBlank() }
        }
    }

    /** Fetches a WebNovelDB novel page and returns its schema.org Book record. */
    private suspend fun webNovelDBBook(url: String): kotlinx.serialization.json.JsonObject? =
        withContext(Dispatchers.IO) {
            runCatching {
                val html = get(url)
                Jsoup.parse(html).select("script[type=\"application/ld+json\"]")
                    .firstNotNullOfOrNull { script ->
                        runCatching {
                            json.parseToJsonElement(script.data()).jsonObject
                        }.getOrNull()?.takeIf { it["@type"]?.jsonPrimitive?.content == "Book" }
                    }
            }.getOrNull()
        }

    private fun webNovelDBAuthors(book: kotlinx.serialization.json.JsonObject): List<String> =
        book["author"]?.jsonArray.orEmpty()
            .mapNotNull { author -> author.jsonObject["name"]?.jsonPrimitive?.contentOrNull() }
            .distinct()

    /**
     * Fetches the work description from Open Library.
     *
     * Open Library stores `description` as either a bare string or an object with
     * a `value`, depending on the record's age, so both shapes are handled.
     */
    suspend fun description(workKey: String): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val body = get("$OL_HOST$workKey.json")
            val description = json.parseToJsonElement(body).jsonObject["description"]
            when {
                description == null -> null
                description is kotlinx.serialization.json.JsonPrimitive ->
                    description.content.cleanBlurb()
                else -> description.jsonObject["value"]?.jsonPrimitive?.content?.cleanBlurb()
            }
        }
    }

    /** Downloads a cover image from any source URL. */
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

    // ──────────────────────────────────────────────────────────────
    // Private: Open Library HTTP
    // ──────────────────────────────────────────────────────────────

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
                .also { logD(TAG, "fetched ${it.length} bytes from $url") }
        } finally {
            connection.disconnect()
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Private: AniList GraphQL
    // ──────────────────────────────────────────────────────────────

    private fun aniListPost(query: String, variables: kotlinx.serialization.json.JsonObject): kotlinx.serialization.json.JsonObject {
        val payload = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }.toString()

        val connection = (URL(ANILIST_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        return try {
            connection.outputStream.use { it.write(payload.toByteArray()) }
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            json.parseToJsonElement(body).jsonObject
        } finally {
            connection.disconnect()
        }
    }

    private fun kotlinx.serialization.json.JsonPrimitive.contentOrNull(): String? =
        content.takeIf { it.isNotBlank() && it != "null" }

    private companion object {
        const val TAG = "BookMetadata"
        const val OL_HOST = "https://openlibrary.org"
        const val ANILIST_ENDPOINT = "https://graphql.anilist.co"
        const val RANOBEDB_HOST = "https://ranobedb.org/api/v0"
        const val WEBNOVELDB_HOST = "https://webnoveldb.com"
        const val TIMEOUT_MS = 12_000
        const val OL_MAX_RESULTS = 5
        const val RANOBEDB_MAX_RESULTS = 5
        const val WEBNOVELDB_MAX_RESULTS = 5

        /** Below this the match is a guess, and a wrong cover is worse than none. */

        const val USER_AGENT = "Skald/1.8 (Android eBook reader; book metadata lookup)"


        // AniList MANGA type covers manga, manhua, manhwa, light novels, web novels.
        private val ANILIST_MEDIA_QUERY = """
            query(${'$'}search: String) {
              Page(perPage: 5) {
                media(search: ${'$'}search, type: MANGA) {
                  id
                  title { romaji english native }
                  coverImage { large }
                  startDate { year }
                  siteUrl
                  staff(perPage: 3) {
                    nodes {
                      name { full }
                    }
                  }
                }
              }
            }
        """.trimIndent()
    }
}

// ──────────────────────────────────────────────────────────────
// Ranking — pure, testable, source-agnostic
// ──────────────────────────────────────────────────────────────

/** Ranks candidates against the query; only those above threshold survive. */
/** Below this the match is a guess, and a wrong cover is worse than none. */
private const val MIN_SCORE = 50

/** Words too common to be evidence that two titles are the same book. */
private val STOPWORDS = setOf(
    "the", "of", "and", "or", "in", "on", "at", "to", "for", "with",
    "an", "is", "it", "by", "from", "as"
)
private val LEADING_ARTICLE = Regex("^(the|a|an)(\\s+|$)")
private val WHITESPACE_RUN = Regex("\\s+")
private val APOSTROPHE = Regex("['\u2019]")
private val NON_ALPHANUMERIC = Regex("[^a-z0-9\\s]+")

fun rankCandidates(
    candidates: List<BookCandidate>,
    queryTitle: String,
    queryAuthor: String
): List<BookCandidate> = candidates
    .map { candidate -> candidate to scoreCandidate(candidate, queryTitle, queryAuthor) }
    .filter { (_, score) -> score >= MIN_SCORE }
    .sortedByDescending { (_, score) -> score }
    .map { (candidate, _) -> candidate }

/**
 * Scores a candidate against the query.
 *
 * Scoring strategy (higher is better):
 *   100  exact normalised title match
 *   80   query tokens are a subset of candidate tokens (candidate is more specific)
 *   60   candidate tokens are a subset of query tokens (query is more specific)
 *   50   normalised title prefix match (query is prefix of candidate or vice versa)
 *   30   significant token overlap (Jaccard >= 0.5)
 *   10   weak token overlap (Jaccard >= 0.3)
 *    0   below threshold
 *
 * Tie-breakers (added to base score):
 *   +10  author match (normalised)
 *   +5   has cover image
 *   +3   has publish year
 *   +2   AniList source (preferred for web/light novels)
 *
 * Threshold: 50 — below this the match is a guess and we return nothing.
 */
internal fun scoreCandidate(
    candidate: BookCandidate,
    queryTitle: String,
    queryAuthor: String
): Int {
    val qTitle = normaliseTitle(queryTitle)
    val cTitle = normaliseTitle(candidate.title)

    val qTokens = tokenise(qTitle)
    val cTokens = tokenise(cTitle)

    // A subset only counts when the two titles are close to the same length.
    // "Lord of the Mysteries" is a subset of "Unlocking the Mysteries of the
    // Lord's Prayer", and scoring that 80 is how a prayer book ended up as a web
    // novel's cover. Beyond a word or two of difference it is a different book,
    // and Jaccard says so.
    val closeInLength = kotlin.math.abs(qTokens.size - cTokens.size) <= 1

    var score = when {
        qTokens.isEmpty() || cTokens.isEmpty() -> 0
        qTitle == cTitle -> 100
        closeInLength && qTokens.all { it in cTokens } -> 80
        closeInLength && cTokens.all { it in qTokens } -> 60
        qTitle == cTitle.removeSuffix(" ") -> 50
        else -> jaccardScore(qTokens, cTokens)
    }

    // Tie-breakers
    if (queryAuthor.isNotBlank()) {
        val matches = candidate.authors
            .any { normaliseAuthor(it).contains(normaliseAuthor(queryAuthor)) }
        // A known author that disagrees is evidence against, not merely an
        // absent bonus. Same title by someone else is usually a different book —
        // a companion, a translation, or an unrelated work that reused a phrase.
        score += if (matches) 10 else -15
    }
    if (candidate.coverUrl != null) score += 5
    if (candidate.firstPublishYear != null) score += 3
    if (candidate.source == MetadataSource.ANILIST) score += 2

    return score
}

/**
 * Normalises a title for comparison:
 *   - lowercase
 *   - strip punctuation and non-alphanumerics (except spaces)
 *   - collapse whitespace
 *   - drop leading articles (the, a, an)
 */
internal fun normaliseTitle(title: String): String {
    var s = title.lowercase()
        // Apostrophes are deleted rather than spaced, so a possessive collapses
        // into one word: "The Clockmaker's Bargain" has to match a user who
        // typed "the clockmakers bargain", and splitting it into "clockmaker s"
        // matches neither spelling.
        .replace(APOSTROPHE, "")
        .replace(NON_ALPHANUMERIC, " ")
        .replace(WHITESPACE_RUN, " ")
        .trim()
    s = LEADING_ARTICLE.replace(s, "")
    return s.trim()
}

/** Normalises an author name for comparison (last-name focus). */
internal fun normaliseAuthor(author: String): String =
    author.lowercase()
        .replace(NON_ALPHANUMERIC, " ")
        .replace(WHITESPACE_RUN, " ")
        .trim()

/** Tokenises a normalised title into alphanumeric words. */
/**
 * Splits into the words that carry meaning.
 *
 * Stopwords are dropped, not merely short ones. "Lord of the Mysteries" and
 * "The mystery of the Lord's Supper" share `of` and `the`, and keeping them was
 * enough overlap to put a theology cover on a web novel — the exact bug this
 * ranking exists to prevent.
 */
internal fun tokenise(s: String): List<String> =
    s.split(" ").filter { it.length >= 2 && it !in STOPWORDS }

/**
 * Jaccard similarity between token sets, mapped to score bands.
 * Returns 0 if below the weak-overlap threshold.
 */
internal fun jaccardScore(a: List<String>, b: List<String>): Int {
    if (a.isEmpty() || b.isEmpty()) return 0
    val setA = a.toSet()
    val setB = b.toSet()
    val intersection = setA.intersect(setB).size
    val union = setA.union(setB).size
    val jaccard = intersection.toDouble() / union
    return when {
        jaccard >= 0.5 -> 30
        jaccard >= 0.3 -> 10
        else -> 0
    }
}

/** Open Library blurbs often carry a trailing source credit; drop it. */
internal fun String.cleanBlurb(): String =
    substringBefore("----").substringBefore("([source]").trim()

// ──────────────────────────────────────────────────────────────
// Test hooks — package-visible for unit tests
// ──────────────────────────────────────────────────────────────


/** Upper bound for one provider's whole chain (RanobeDB is up to 6 requests). */
internal const val PROVIDER_TIMEOUT_MS = 20_000L

/**
 * Runs every provider in parallel and concatenates the results in the order given.
 *
 * Each provider is isolated: a throw or a timeout yields an empty list for that
 * provider only, instead of cancelling its siblings (supervisorScope) or failing the
 * whole search. Caller cancellation still propagates.
 */
internal suspend fun <T> gatherInOrder(
    vararg providers: suspend () -> List<T>,
    timeoutMs: Long = PROVIDER_TIMEOUT_MS
): List<T> = supervisorScope {
    providers.map { provider ->
        async {
            try {
                withTimeoutOrNull(timeoutMs) { provider() }.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Providers log their own failures; one bad source must not sink the rest.
                emptyList()
            }
        }
    }.awaitAll().flatten()
}
