/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import androidx.compose.ui.text.AnnotatedString
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.plugin.TextFilters
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList

/**
 * [TextFilters] over the enabled filter plugins, in plugin-id order.
 *
 * Display text is filtered per run of consecutive paragraphs, cut into
 * pieces of at most [MAX_PIECE_CHARS]. Results are cached by content, so a
 * re-opened book or a repeated request is cheap. A piece that comes back with
 * a different paragraph count is fitted back to the original count, because
 * reading positions are list indices.
 */
class PluginTextFilters(
    private val registry: PluginRegistry,
    private val host: PluginHost
) : TextFilters {

    private val cache = object : LinkedHashMap<String, List<String>>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>) = size > CACHE_ENTRIES
    }

    /** One unit of filter work: list indices of consecutive paragraphs within one chapter. */
    private class Piece(val indices: List<Int>, val chapter: Int, val lines: List<String>, val key: String)

    private fun filters(stage: FilterStage): List<LoadedPlugin> =
        registry.usable(PluginKind.FILTER).filter { it.manifest.filterStage == stage }.sortedBy { it.manifest.id }

    override suspend fun forDisplay(bookId: Int, text: List<ReaderText>): List<ReaderText> =
        forDisplayUpdates(bookId, text, 0).toList().lastOrNull() ?: text

    override fun forDisplayUpdates(bookId: Int, text: List<ReaderText>, focusIndex: Int): Flow<List<ReaderText>> {
        val filters = filters(FilterStage.DISPLAY)
        if (filters.isEmpty()) return emptyFlow()
        val pieces = plan(bookId, text, filters.joinToString(",") { it.sha256 })
        return flow {
            val out = text.toMutableList()
            var changed = false
            val pending = ArrayList<Piece>()
            for (piece in pieces) {
                val cached = synchronized(cache) { cache[piece.key] }
                if (cached == null) pending += piece else changed = apply(out, piece, cached) || changed
            }
            if (changed) emit(out.toList())
            pending.sortBy { abs(it.indices.first() - focusIndex) }
            var lastEmit = System.nanoTime()
            changed = false
            for ((n, piece) in pending.withIndex()) {
                changed = apply(out, piece, filterPiece(bookId, piece, filters)) || changed
                val now = System.nanoTime()
                if (changed && (now - lastEmit > EMIT_INTERVAL_NS || n == pending.lastIndex)) {
                    emit(out.toList())
                    lastEmit = now
                    changed = false
                }
            }
        }
    }

    override suspend fun forSpeech(bookId: Int, text: String, includeDisplay: Boolean): String {
        var current = text
        val stages = if (includeDisplay) filters(FilterStage.DISPLAY) + filters(FilterStage.SPEECH) else filters(FilterStage.SPEECH)
        for (plugin in stages) {
            current = runFilter(plugin, current, bookId, -1) ?: current
        }
        // An empty request makes some engines error out mid-chapter: say the original instead.
        return if (current.isBlank() && text.isNotBlank()) text else current
    }

    /** Pieces of [text]: runs of paragraphs between other items, cut at [MAX_PIECE_CHARS]. */
    private fun plan(bookId: Int, text: List<ReaderText>, signature: String): List<Piece> {
        val pieces = ArrayList<Piece>()
        var chapter = -1
        var current = ArrayList<Int>()
        var chars = 0
        fun flush() {
            if (current.isEmpty()) return
            val lines = current.map { (text[it] as ReaderText.Text).line.text }
            val input = lines.joinToString("\n")
            val ch = chapter.coerceAtLeast(0)
            pieces += Piece(current, ch, lines, "$signature|$bookId|$ch|${input.length}|${input.hashCode()}")
            current = ArrayList(); chars = 0
        }
        for ((index, item) in text.withIndex()) {
            if (item !is ReaderText.Text) {
                flush()
                if (item is ReaderText.Chapter) chapter++
                continue
            }
            val len = item.line.length + 1
            if (chars + len > MAX_PIECE_CHARS) flush()
            current += index; chars += len
        }
        flush()
        return pieces
    }

    /** Writes [filtered] into [out] where it differs; true if anything changed. */
    private fun apply(out: MutableList<ReaderText>, piece: Piece, filtered: List<String>): Boolean {
        var changed = false
        piece.indices.forEachIndexed { k, index ->
            if (filtered[k] != piece.lines[k]) {
                out[index] = ReaderText.Text(AnnotatedString(filtered[k]))
                changed = true
            }
        }
        return changed
    }

    private suspend fun filterPiece(bookId: Int, piece: Piece, filters: List<LoadedPlugin>): List<String> {
        val input = piece.lines.joinToString("\n")
        var current = input
        for (plugin in filters) current = runFilter(plugin, current, bookId, piece.chapter) ?: current
        val fitted = if (current == input) piece.lines else fit(current.split('\n'), piece.lines.size)
        synchronized(cache) { cache[piece.key] = fitted }
        return fitted
    }

    private suspend fun runFilter(plugin: LoadedPlugin, text: String, bookId: Int, chapter: Int): String? = try {
        PluginTextFilter(plugin, host).apply(text, bookId, chapter)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        host.services.log.log(plugin.manifest.id, LOG_ERROR, "filter failed, text left unchanged: ${e.message}")
        null
    }

    companion object {
        const val MAX_PIECE_CHARS = 16_000
        private const val CACHE_ENTRIES = 4_000
        private const val EMIT_INTERVAL_NS = 500_000_000L
        private const val LOG_ERROR = 3

        /**
         * [lines] fitted to [count] entries: missing ones become empty; when
         * there are too many, blank ones go first, then the rest join the last.
         */
        fun fit(lines: List<String>, count: Int): List<String> {
            val candidate = if (lines.size > count) lines.filter { it.isNotBlank() } else lines
            return when {
                candidate.size == count -> candidate
                candidate.size < count -> candidate + List(count - candidate.size) { "" }
                else -> candidate.take(count - 1) + candidate.drop(count - 1).joinToString("\n")
            }
        }
    }
}
