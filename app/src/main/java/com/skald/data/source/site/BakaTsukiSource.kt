/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/bakaTsuki.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import java.io.IOException
import java.net.URLDecoder
import java.text.Normalizer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup

/**
 * A MediaWiki host, driven entirely through its `api.php` JSON API: the
 * catalogue is the wiki's own English light novel category, search is scored
 * locally over it (plus the wiki's prefix/full-text passes), chapters are the
 * internal anchors of a project's parsed page and each chapter is one wiki
 * page rendered through the parse API.
 */
class BakaTsukiSource : HtmlSource(
    SiteConfig(id = "bakatsuki", name = "Baka-Tsuki", baseUrl = "https://www.baka-tsuki.org/project/")
) {

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var catalogueCache: List<String>? = null

    private fun apiUrl(): String = absolute("api.php")

    override suspend fun fetchPopular(): List<OnlineBook> =
        attachCovers(getCatalogue().mapNotNull(::toNovel))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        val catalogue = runCatching { getCatalogue() }.getOrDefault(emptyList())
        val catalogueSet = catalogue.toSet()
        val scored = linkedMapOf<String, Int>()
        for (title in catalogue) {
            val value = score(title, term)
            if (value > 0) scored[title] = value
        }

        val prefix = runCatching {
            query(
                "action" to "query", "list" to "prefixsearch", "pssearch" to term,
                "psnamespace" to "0", "pslimit" to "50"
            ).path("query", "prefixsearch")
        }.getOrDefault(emptyList())
        val fullText = runCatching {
            query(
                "action" to "query", "list" to "search", "srsearch" to term,
                "srnamespace" to "0", "srlimit" to "50"
            ).path("query", "search")
        }.getOrDefault(emptyList())

        for (element in prefix + fullText) {
            val title = (element as? JsonObject)?.str("title").orEmpty()
            if (title.isEmpty() || !isNovelTitle(title, catalogueSet) || scored.containsKey(title)) continue
            val value = score(title, term) - 50
            if (value > 0) scored[title] = value
        }

        val ranked = scored.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(PAGE_SIZE)
            .map { it.key }
        return attachCovers(ranked.mapNotNull(::toNovel))
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val requestedTitle = book.remoteId.replace('_', ' ').trim()
        if (requestedTitle.isEmpty()) return emptyList()

        val html = runCatching {
            query(
                "action" to "parse", "page" to requestedTitle, "prop" to "text",
                "disableeditsection" to "1", "disabletoc" to "1", "redirects" to "1"
            ).obj("parse")?.str("text")
        }.getOrNull().orEmpty()
        if (html.isBlank()) return emptyList()

        val doc = Jsoup.parse(html)
        val prefixes = mutableListOf("${requestedTitle}:")
        val shortTitle = requestedTitle.substringBefore(':').trim()
        if (shortTitle.isNotEmpty() && shortTitle != requestedTitle) prefixes.add("$shortTitle:")

        val seen = mutableSetOf<String>()
        data class Candidate(val title: String, val name: String, val volume: Int?, val isFullText: Boolean, val order: Int)
        val candidates = mutableListOf<Candidate>()
        var order = 0
        for (anchor in doc.select("a[href]")) {
            if (anchor.hasClass("new") || anchor.hasClass("external")) continue
            val href = anchor.attr("href")
            if (href.isEmpty() || href.startsWith("http://") || href.startsWith("https://") || href.startsWith("//")) continue
            if (FILE_LINK_PATTERN.containsMatchIn(href) || href.contains("action=edit")) continue
            val rawTitle = anchor.attr("title").trim()
            if (rawTitle.isEmpty() || rawTitle.endsWith("(page does not exist)", ignoreCase = true)) continue
            val title = rawTitle.replace('_', ' ')
            val prefix = prefixes.firstOrNull { title.startsWith(it) } ?: continue
            if (NAMESPACE_PATTERN.containsMatchIn(title)) continue
            val label = anchor.text().replace(Regex("\\s+"), " ").trim()
            val suffix = title.removePrefix(prefix).trim()
            if (NON_CHAPTER_PATTERN.containsMatchIn(suffix)) continue
            if (!seen.add(title)) continue
            val volume = VOLUME_PATTERN.find(suffix)?.groupValues?.get(1)?.toIntOrNull()
            val isFullText = FULL_TEXT_PATTERN.containsMatchIn(suffix) ||
                FULL_TEXT_EXACT.matches(anchor.text().trim())
            candidates.add(
                Candidate(
                    title = title,
                    name = label.ifBlank { suffix },
                    volume = volume,
                    isFullText = isFullText,
                    order = order++
                )
            )
        }

        // A volume's "Full Text" page duplicates its chapters; keep it only
        // when nothing else is readable for that volume.
        val chaptersPerVolume = candidates.filter { !it.isFullText }.groupingBy { it.volume }.eachCount()
        return candidates
            .filter { !it.isFullText || chaptersPerVolume[it.volume] == null }
            .sortedWith(compareBy({ it.volume ?: Int.MAX_VALUE }, { it.order }))
            .mapIndexed { index, candidate ->
                OnlineChapter(
                    index = index,
                    title = candidate.name.ifBlank { "Chapter ${index + 1}" },
                    url = absolute(candidate.title.replace(' ', '_'))
                )
            }
    }

    override suspend fun fetchChapterText(url: String): String {
        val marker = config.site.trimEnd('/') + "/"
        val raw = url.substringAfter(marker, "").substringBefore('#')
        val title = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            .replace('_', ' ').trim()
        if (title.isEmpty()) return ""
        val html = runCatching {
            query(
                "action" to "parse", "page" to title, "prop" to "text",
                "disableeditsection" to "1", "disabletoc" to "1", "redirects" to "1"
            ).obj("parse")?.str("text")
        }.getOrNull().orEmpty()
        if (html.isBlank()) return ""
        val doc = Jsoup.parse(html)
        doc.select(
            ".mw-editsection, #toc, .toc, .navbox, .printfooter, .catlinks, " +
                ".mw-jump-link, .noprint, #siteSub, .mw-empty-elt, #contentSub, script, style"
        ).remove()
        doc.select("table").forEach { table ->
            if (NAV_TABLE_PATTERN.containsMatchIn(table.text())) table.remove()
        }
        return doc.body().readableText()
    }

    private fun query(vararg params: Pair<String, String>): JsonObject {
        val query = params.joinToString("&") { "${encode(it.first)}=${encode(it.second)}" }
        val root = parseJson(fetchString("${apiUrl()}?format=json&formatversion=2&$query"))
        if (root.obj("error") != null) throw IOException("Baka-Tsuki API error.")
        return root
    }

    private fun categoryMembers(category: String): List<String> {
        val titles = mutableListOf<String>()
        var cont: String? = null
        do {
            val args = mutableListOf(
                "action" to "query",
                "list" to "categorymembers",
                "cmtitle" to "Category:$category",
                "cmnamespace" to "0",
                "cmtype" to "page",
                "cmlimit" to "500"
            )
            cont?.let { args.add("cmcontinue" to it) }
            val root = query(*args.toTypedArray())
            for (member in root.path("query", "categorymembers")) {
                val title = (member as? JsonObject)?.str("title").orEmpty()
                if (title.isNotEmpty()) titles.add(title)
            }
            cont = root.obj("continue")?.str("cmcontinue")?.ifEmpty { null }
        } while (cont != null)
        return titles
    }

    private fun getCatalogue(): List<String> {
        catalogueCache?.let { return it }
        synchronized(this) {
            catalogueCache?.let { return it }
            val titles = categoryMembers(CATALOGUE_CATEGORY)
                .filter { !SUBPAGE_PATTERN.containsMatchIn(it) }
                .distinct()
                .sorted()
            catalogueCache = titles
            return titles
        }
    }

    /** Cover thumbnails are cosmetic; failed batches keep the placeholder. */
    private fun attachCovers(novels: List<OnlineBook>): List<OnlineBook> {
        val covers = mutableMapOf<String, String>()
        for (batch in novels.take(COVER_BATCH_LIMIT).map { it.title }.chunked(50)) {
            runCatching {
                query(
                    "action" to "query",
                    "titles" to batch.joinToString("|"),
                    "prop" to "pageimages",
                    "piprop" to "thumbnail",
                    "pithumbsize" to "300",
                    "pilimit" to "50"
                ).path("query", "pages").forEach { element ->
                    val page = element as? JsonObject ?: return@forEach
                    val thumb = page.obj("thumbnail")?.str("source").orEmpty()
                    val title = page.str("title")
                    if (thumb.isNotEmpty() && title.isNotEmpty()) covers[title] = thumb
                }
            }
        }
        return novels.map { covers[it.title]?.let { cover -> it.copy(coverUrl = cover) } ?: it }
    }

    private fun toNovel(title: String): OnlineBook? =
        book(title = title, url = title.trim().replace(' ', '_'))

    private fun isNovelTitle(title: String, catalogueSet: Set<String>): Boolean {
        if (title in catalogueSet) return true
        if (title.contains(':')) return false
        if (PARENTHETICAL_SUFFIX.containsMatchIn(title)) return false
        return !SUBPAGE_PATTERN.containsMatchIn(title) && !NON_ENGLISH_PATTERN.containsMatchIn(title)
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    private fun score(title: String, term: String): Int {
        val a = normalize(title)
        val b = normalize(term)
        if (a.isEmpty() || b.isEmpty()) return 0
        if (a == b) return 1000
        if (a.startsWith(b)) return 900 - minOf(a.length - b.length, 99)
        if (a.contains(b)) return 800 - minOf(a.length - b.length, 99)
        val queryTokens = b.split(' ').filter { it.isNotEmpty() }
        val titleTokens = a.split(' ').filter { it.isNotEmpty() }
        val matched = queryTokens.count { token -> titleTokens.any { it.startsWith(token) } }
        if (matched == queryTokens.size) return 700 - minOf(a.length, 99)
        if (matched > 0) return matched * 500 / queryTokens.size
        return 0
    }

    private fun parseJson(body: String): JsonObject =
        runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
            throw IOException("Baka-Tsuki returned invalid JSON.", it)
        }

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()

    /** Two-level lookup that degrades to an empty list. */
    private fun JsonObject.path(first: String, second: String): List<JsonElement> =
        obj(first)?.arr(second) ?: emptyList()

    private companion object {
        const val PAGE_SIZE = 40
        const val COVER_BATCH_LIMIT = 100
        const val CATALOGUE_CATEGORY = "Light novel (English)"

        val SUBPAGE_PATTERN = Regex(
            """:"(?:\s*)(?:Volume|Vol\.?|Chapter|Part|Book|Full[_ ]Text|Illustrations?|Prologue|Epilogue|""" +
                """Afterword|Side[_ ]Stor(?:y|ies)|Short[_ ]Stor(?:y|ies)|Names[_ ]and[_ ]Terminology|""" +
                """Registration|Registry|Updates?|Staff|Guidelines|Format|Historique|Enregistrement)""",
            RegexOption.IGNORE_CASE
        )
        val NON_CHAPTER_PATTERN = Regex(
            """^(?:Registration|Registry|Archives?|Staff|Guidelines?|Updates?|Format|Names[\s_]and[\s_]Terminology|""" +
                """Terminology|Translation|Translators?|Editors?|Discussion|Sandbox|Talk|Status|References?|""" +
                """Credits?|To-?do|Feedback|Preview|Announcements?)""",
            RegexOption.IGNORE_CASE
        )
        val NON_ENGLISH_PATTERN = Regex(
            """(?:^|[\s(\[~\-_])(?:fran[cç]ais|espa[nñ]ol|spanish|french|german|deutsch|italian|italiano|polski|polish|""" +
                """portugu[eê]s|portuguese|brazilian|russian|swedish|svenska|indonesia|indonesian|vietnamese|chinese|thai|""" +
                """turkish|t[uü]rk[cç]e|arabic|korean|japanese|dutch|nederlands|hungarian|magyar|romanian|greek|hebrew|""" +
                """persian|farsi|czech|bulgarian|serbian|croatian|finnish|danish|norwegian|ukrainian|latvian|lithuanian|""" +
                """estonian|slovak|slovenian|catalan|filipino|tagalog|malay|hindi|bengali|tamil|urdu)(?:$|[\s)\]~\-_:])|""" +
                """[\s\-~_](?:FR|PL|ES|DE|IT|PT|RU|VN|CN|TH|TR|AR|KR|JP|NL|HU|RO|GR|CZ|BG|RS|HR|FI|DK|NO|UA|SE|ID)$""",
            RegexOption.IGNORE_CASE
        )
        val PARENTHETICAL_SUFFIX = Regex("""[^)]*\)\s*$""")
        val NAMESPACE_PATTERN = Regex("""^(?:File|Image|Category|Template|Help|User|Talk|Special):""", RegexOption.IGNORE_CASE)
        val FILE_LINK_PATTERN = Regex("""\.(?:pdf|epub|mobi|zip|rar|7z|docx?)$""", RegexOption.IGNORE_CASE)
        val VOLUME_PATTERN = Regex("""(?:Volume|Vol\.?)[\s_]*(\d+)""", RegexOption.IGNORE_CASE)
        val FULL_TEXT_PATTERN = Regex("""Full[\s_]*Text""", RegexOption.IGNORE_CASE)
        val FULL_TEXT_EXACT = Regex("""^Full[\s_]*Text$""", RegexOption.IGNORE_CASE)
        val NAV_TABLE_PATTERN = Regex("""Back to|Return to|Forward to|Main Page""")
    }
}
