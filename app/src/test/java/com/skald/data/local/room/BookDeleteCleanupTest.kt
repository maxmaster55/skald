/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.skald.data.local.dto.AudiobookChapterEntity
import com.skald.data.local.dto.AudiobookEntity
import com.skald.data.local.dto.ChatMessageEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Rows with no foreign key must be removed explicitly when a book goes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BookDeleteCleanupTest {

    private lateinit var db: BookDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Application>(),
            BookDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun audiobookWithChapter(bookId: Int): Long {
        val id = db.audiobookDao.upsert(
            AudiobookEntity(
                bookId = bookId, status = "COMPLETE", progress = 1f, outputUri = null,
                durationMs = 0, error = null, createdAt = 0, updatedAt = 0
            )
        )
        db.audiobookDao.upsertChapter(
            AudiobookChapterEntity(
                audiobookId = id, chapterId = 1, chapterIndex = 0, outputUri = null,
                durationMs = 0, status = "COMPLETE", error = null, updatedAt = 0
            )
        )
        return id
    }

    @Test
    fun `chapters of the deleted book go, other books keep theirs`() = runBlocking {
        val doomed = audiobookWithChapter(bookId = 1)
        val kept = audiobookWithChapter(bookId = 2)

        db.audiobookDao.deleteChaptersForBook(1)
        db.audiobookDao.deleteForBook(1)

        assertEquals(0, db.audiobookDao.getChapters(doomed).size)
        assertEquals(1, db.audiobookDao.getChapters(kept).size)
    }

    @Test
    fun `chat history is deletable per book`() = runBlocking {
        db.chatMessageDao.insert(ChatMessageEntity(bookId = 1, role = "user", text = "hi", answered = false, createdAt = 0))
        db.chatMessageDao.insert(ChatMessageEntity(bookId = 2, role = "user", text = "yo", answered = false, createdAt = 0))
        db.chatMessageDao.deleteForBook(1)
        assertEquals(0, db.chatMessageDao.observeForBook(1).first().size)
        assertEquals(1, db.chatMessageDao.observeForBook(2).first().size)
    }
}
