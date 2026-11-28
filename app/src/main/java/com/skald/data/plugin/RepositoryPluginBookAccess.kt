/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import com.skald.domain.model.reader.ReaderText
import com.skald.domain.repository.BookRepository
import kotlinx.coroutines.runBlocking

/**
 * `book_info` / `chapter_text` over the library. Host imports are
 * synchronous and already run on a plugin worker thread, so this blocks on
 * the repository. The last parsed book is cached: a widget typically asks
 * for the info and then a few chapters of the same book.
 */
class RepositoryPluginBookAccess(private val books: BookRepository) : PluginBookAccess {

    private data class Parsed(val book: PluginBook, val texts: List<String>)

    @Volatile private var cache: Parsed? = null

    override fun book(bookId: Int): PluginBook? = parsed(bookId)?.book

    override fun chapterText(bookId: Int, chapter: Int): String? = parsed(bookId)?.texts?.getOrNull(chapter)

    private fun parsed(bookId: Int): Parsed? {
        cache?.takeIf { it.book.id == bookId }?.let { return it }
        return runBlocking {
            val book = books.getBook(bookId).getOrNull() ?: return@runBlocking null
            val text = books.getText(bookId).getOrNull() ?: return@runBlocking null
            val (titles, texts) = splitChapters(book.title, text)
            Parsed(
                PluginBook(bookId, book.title, book.author.getAsString().orEmpty(),
                    titles.mapIndexed { i, t -> PluginChapterInfo(i, t) }, book.progress),
                texts
            )
        }?.also { cache = it }
    }

    companion object {
        /** Chapter titles and plain texts; text before the first heading becomes a chapter named [bookTitle]. */
        fun splitChapters(bookTitle: String, text: List<ReaderText>): Pair<List<String>, List<String>> {
            val titles = mutableListOf<String>()
            val bodies = mutableListOf<StringBuilder>()
            for (item in text) {
                when (item) {
                    is ReaderText.Chapter -> { titles += item.title; bodies += StringBuilder() }
                    is ReaderText.Text -> {
                        if (bodies.isEmpty()) { titles += bookTitle; bodies += StringBuilder() }
                        bodies.last().apply { if (isNotEmpty()) append('\n') }.append(item.line.text)
                    }
                    else -> Unit
                }
            }
            return titles to bodies.map { it.toString() }
        }
    }
}
