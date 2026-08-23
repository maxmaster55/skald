/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

// Source logic ported from lnreader-plugins 'english/inoveltranslation.ts' (MIT).

package com.skald.data.source.site

import com.skald.data.source.HtmlSource
import com.skald.data.source.SiteConfig
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup

/**
 * Payload CMS catalogue (`/api/novels`) whose synopses and chapter bodies are
 * Lexical editor documents embedded in the server-rendered page stream.
 */
class INovelTranslationSource : HtmlSource(
    SiteConfig(id = "inoveltranslation", name = "iNovelTranslation", baseUrl = "https://inoveltranslation.com")
) {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun fetchPopular(): List<OnlineBook> =
        parseNovelList(fetchJson("/api/novels?limit=$PAGE_LIMIT&page=1"))

    override suspend fun fetchSearch(query: String): List<OnlineBook> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        return parseNovelList(
            fetchJson("/api/novels?where%5Btitle%5D%5Bcontains%5D=${encode(term)}&limit=$PAGE_LIMIT&page=1")
        )
    }

    override suspend fun fetchChapters(book: OnlineBook): List<OnlineChapter> {
        val id = book.remoteId.substringAfterLast('/')
        if (id.isEmpty()) return emptyList()

        val listing = runCatching {
            fetchJson("/api/chapters?where%5Bnovel%5D%5Bequals%5D=$id&limit=$CHAPTER_LIMIT&depth=0").arr("docs")
        }.getOrDefault(emptyList())

        return listing.mapNotNull { element ->
            val chapter = element as? JsonObject ?: return@mapNotNull null
            val number = chapter.str("chapter").toDoubleOrNull() ?: return@mapNotNull null
            val titleSuffix = chapter.str("title").takeIf { it.isNotEmpty() }?.let { " - $it" }.orEmpty()
            val locked = chapter.str("tier") !in listOf("", "null")
            number to OnlineChapter(
                index = 0,
                title = "Ch. ${formatNumber(number)}${if (locked) " 🔒" else ""}$titleSuffix",
                url = absolute("/chapters/${chapter.str("id")}")
            )
        }.sortedBy { it.first }.mapIndexed { index, (_, chapter) ->
            chapter.copy(index = index)
        }
    }

    private fun formatNumber(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()

    override suspend fun fetchChapterText(url: String): String {
        val html = fetchString(url)

        // Server-rendered fallback: the rich-text section of the reader page.
        val section = Jsoup.parse(html).selectFirst("main > section[data-sentry-component=\"RichText\"]")
        if (section != null && section.text().isNotBlank()) return section.readableText()

        // Otherwise mine the page stream for the Lexical document and balance
        // braces out of the raw (possibly escaped) payload.
        for (signature in LEXICAL_SIGNATURES) {
            val at = html.indexOf(signature)
            if (at < 0) continue
            var start = html.lastIndexOf('{', at)
            if (start < 0) break
            val balanced = balanceFrom(html, start) ?: break
            val cleaned = CONTROL_CHARS.replace(balanced, "")
            val parsed = runCatching { json.parseToJsonElement(cleaned).jsonObject }.getOrNull()
                ?: runCatching {
                    json.parseToJsonElement(
                        ESCAPED_QUOTES.replace(cleaned, "\"")
                    ).jsonObject
                }.getOrNull()
                ?: break
            val root = parsed.obj("root") ?: parsed.obj("content")?.obj("root") ?: parsed
            val text = lexicalToText(root.arr("children")).trim()
            if (text.isNotEmpty()) return text
        }
        return ""
    }

    /** Lexical nodes flattened to paragraphs; lists keep their bullets. */
    private fun lexicalToText(children: List<JsonElement>): String = buildString {
        for (element in children) {
            val node = element as? JsonObject ?: continue
            when (node.str("type")) {
                "paragraph" -> append(lexicalToText(node.arr("children"))).append("\n\n")
                "text" -> append(node.str("text"))
                "linebreak" -> append('\n')
                "listitem" -> append("• ").append(lexicalToText(node.arr("children"))).append('\n')
                "list", "heading" -> append(lexicalToText(node.arr("children")))
                else -> append(lexicalToText(node.arr("children")))
            }
        }
    }

    private fun balanceFrom(source: String, start: Int): String? {
        var braces = 0
        var inString = false
        var escaped = false
        for (i in start until source.length) {
            when {
                escaped -> escaped = false
                source[i] == '\\' -> escaped = true
                source[i] == '"' -> inString = !inString
                !inString && source[i] == '{' -> braces++
                !inString && source[i] == '}' -> {
                    braces--
                    if (braces == 0) return source.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun parseNovelList(response: JsonObject): List<OnlineBook> =
        response.arr("docs").mapNotNull { element ->
            val doc = element as? JsonObject ?: return@mapNotNull null
            book(
                title = doc.str("title"),
                url = "/novels/${doc.str("id")}",
                coverUrl = doc.obj("cover")?.str("url")?.takeIf { it.isNotEmpty() }?.let { absolute(it) }
            )
        }

    private fun fetchJson(path: String): JsonObject =
        runCatching { json.parseToJsonElement(fetchString(config.site + path)).jsonObject }
            .getOrDefault(JsonObject(emptyMap()))

    private fun JsonObject.str(key: String): String {
        val value = this[key]
        if (value == null || value is JsonNull) return ""
        return runCatching { value.jsonPrimitive.content }.getOrDefault("")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.arr(key: String): List<JsonElement> = this[key] as? JsonArray ?: emptyList()

    private companion object {
        const val PAGE_LIMIT = 50
        const val CHAPTER_LIMIT = 999
        val LEXICAL_SIGNATURES = listOf(
            "\"root\":{\"type\":\"root\"",
            "\\\"root\\\":{\\\"type\\\":\\\"root\\\"",
            "\"children\":[{\"type\":\"paragraph\"",
            "\\\"children\\\":[{\\\"type\\\":\\\"paragraph\\\""
        )
        val CONTROL_CHARS = Regex("""[\x00-\x1F\x7F-\x9F]""")
        val ESCAPED_QUOTES = Regex("""\\"""")
    }
}
