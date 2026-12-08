/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.skald.data.local.dto.BookEntity
import com.skald.data.local.dto.HistoryEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibraryHistoryJoinTest {

    private lateinit var db: BookDatabase

    @Before
    fun open() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            BookDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun close() = db.close()

    private fun book(title: String) = BookEntity(
        title = title, author = "a", description = null, filePath = "/$title",
        scrollIndex = 0, scrollOffset = 0, progress = 0f, categories = emptyList()
    )

    @Test
    fun `one query returns each book with its latest open, null when never opened`() = runTest {
        val dune = db.bookDao.insertBook(book("Dune")).toInt()
        val emma = db.bookDao.insertBook(book("Emma")).toInt()
        val dracula = db.bookDao.insertBook(book("Dracula")).toInt()
        db.historyDao.insertHistory(HistoryEntity(bookId = dune, time = 10))
        db.historyDao.insertHistory(HistoryEntity(bookId = dune, time = 30))
        db.historyDao.insertHistory(HistoryEntity(bookId = dune, time = 20))
        db.historyDao.insertHistory(HistoryEntity(bookId = dracula, time = 5))

        val rows = db.bookDao.searchBooksWithLastOpened("")

        assertEquals(db.bookDao.searchBooks("").map { it.id }, rows.map { it.book.id })
        assertEquals(
            mapOf(dune to 30L, emma to null, dracula to 5L),
            rows.associate { it.book.id to it.lastOpened }
        )
    }

    @Test
    fun `title filter matches searchBooks`() = runTest {
        db.bookDao.insertBook(book("Dune"))
        db.bookDao.insertBook(book("Emma"))
        db.bookDao.insertBook(book("Dracula"))

        for (query in listOf("d", "DU", "emm", "zzz")) {
            assertEquals(
                query,
                db.bookDao.searchBooks(query).map { it.id },
                db.bookDao.searchBooksWithLastOpened(query).map { it.book.id }
            )
        }
    }
}
