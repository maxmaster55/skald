/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import com.skald.data.source.OnlineSource
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonPrimitive

private val abiJson = PluginManifest.json

private fun args(vararg pairs: Pair<String, JsonElement>) = JsonObject(mapOf(*pairs))

private fun JsonElement.text(what: String): String =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw PluginException.Abi("$what must return a string")

/** A `source` plugin as an [OnlineSource]; id is `plugin:<plugin id>`. */
class PluginOnlineSource(private val plugin: LoadedPlugin, private val host: PluginHost) : OnlineSource {

    init { require(plugin.manifest.kind == PluginKind.SOURCE) { "${plugin.manifest.id} is not a source plugin" } }

    @Serializable
    private data class WireBook(val id: String, val title: String, val author: String = "", val url: String, val coverUrl: String? = null)

    @Serializable
    private data class WireChapter(val index: Int, val title: String, val url: String? = null)

    override val id: String = ID_PREFIX + plugin.manifest.id
    override val name: String = plugin.manifest.name

    override suspend fun search(query: String) = books(PluginAbi.FN_SEARCH, args("query" to JsonPrimitive(query)))

    override suspend fun popular() = books(PluginAbi.FN_POPULAR, args())

    override suspend fun searchByTopic(topic: String): List<OnlineBook> = search(topic).getOrDefault(emptyList())

    override suspend fun chapters(book: OnlineBook): Result<List<OnlineChapter>> = attempt {
        val out = host.invoke(plugin, PluginAbi.FN_CHAPTERS, args("book" to wire(book)))
        abiJson.decodeFromJsonElement<List<WireChapter>>(out).map { OnlineChapter(it.index, it.title, it.url) }
    }

    override suspend fun chapterContent(book: OnlineBook, chapter: OnlineChapter): Result<String> = attempt {
        val wireChapter = abiJson.encodeToJsonElement(WireChapter(chapter.index, chapter.title, chapter.url))
        host.invoke(plugin, PluginAbi.FN_CHAPTER_TEXT, args("book" to wire(book), "chapter" to wireChapter))
            .text("${plugin.manifest.id}.chapter_text")
    }

    override suspend fun textOf(book: OnlineBook): Result<String> {
        val chapters = chapters(book).getOrElse { return Result.failure(it) }
        val parts = ArrayList<String>(chapters.size)
        for (c in chapters) parts += chapterContent(book, c).getOrElse { return Result.failure(it) }
        return Result.success(parts.joinToString("\n\n"))
    }

    private suspend fun books(fn: String, args: JsonObject): Result<List<OnlineBook>> = attempt {
        abiJson.decodeFromJsonElement<List<WireBook>>(host.invoke(plugin, fn, args)).map {
            OnlineBook(sourceId = id, remoteId = it.id, title = it.title, author = it.author, coverUrl = it.coverUrl, url = it.url)
        }
    }

    private fun wire(book: OnlineBook) =
        abiJson.encodeToJsonElement(WireBook(book.remoteId, book.title, book.author, book.url, book.coverUrl))

    companion object {
        const val ID_PREFIX = "plugin:"
    }
}

/** A `filter` plugin: rewrites chapter text. */
class PluginTextFilter(private val plugin: LoadedPlugin, private val host: PluginHost) {

    init { require(plugin.manifest.kind == PluginKind.FILTER) { "${plugin.manifest.id} is not a filter plugin" } }

    val id: String get() = plugin.manifest.id

    suspend fun apply(text: String, bookId: Int, chapter: Int): String =
        host.invoke(plugin, PluginAbi.FN_FILTER, args(
            "text" to JsonPrimitive(text), "bookId" to JsonPrimitive(bookId), "chapter" to JsonPrimitive(chapter)
        )).text("$id.filter")
}

/** A `widget` plugin: returns a card object (`type` + fields, docs/plugins.md). */
class PluginWidget(private val plugin: LoadedPlugin, private val host: PluginHost) {

    init { require(plugin.manifest.kind == PluginKind.WIDGET) { "${plugin.manifest.id} is not a widget plugin" } }

    val id: String get() = plugin.manifest.id

    suspend fun render(bookId: Int, chapter: Int?): JsonObject {
        val card = host.invoke(plugin, PluginAbi.FN_RENDER, args(
            "bookId" to JsonPrimitive(bookId),
            "chapter" to (chapter?.let(::JsonPrimitive) ?: JsonNull),
            "now" to JsonPrimitive(host.services.clock()),
            "tzOffsetMinutes" to JsonPrimitive(host.services.tzOffsetMinutes())
        )) as? JsonObject ?: throw PluginException.Abi("$id.render must return an object")
        if ((card["type"] as? JsonPrimitive)?.isString != true) throw PluginException.Abi("$id.render card has no type")
        return card
    }

    companion object {
        fun typeOf(card: JsonObject): String = card["type"]!!.jsonPrimitive.content
    }
}

/** [block] as a [Result], letting cancellation through (sources never throw past the repository). */
private inline fun <T> attempt(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
