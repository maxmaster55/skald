/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.stages

import android.app.Application
import androidx.compose.ui.text.AnnotatedString
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.skald.data.analysis.AnalysisContext
import com.skald.data.compute.ComputeReports
import com.skald.data.local.room.BookDatabase
import com.skald.data.models.CustomModelStore
import com.skald.data.tts.CharacterAnalyzerProvider
import com.skald.data.tts.TtsPreferences
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.repository.BookRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/**
 * The chapter and character stages run end to end against a real in-memory
 * database, on the heuristic (no model). Both regressions here emptied or
 * scrambled real casts: every "Mr." character was dropped because the
 * appearance search looked for "mr darcy" in text that says "Mr. Darcy", and
 * chunk numbering restarted in every chapter, so first/last-chapter ranges
 * came out backwards.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CharacterPipelineTest {

    private lateinit var app: Application
    private lateinit var db: BookDatabase

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, BookDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `honorific characters are kept and chapter ranges follow reading order`() = runBlocking {
        val chapterOne = listOf(
            "“Good morning,” said Mr. Darcy.",
            "“Is it?” replied Elizabeth.",
            "“It certainly is,” said Mr. Darcy.",
            "“Then I am glad,” said Elizabeth."
        )
        val chapterTwo = listOf(
            "“Where is everyone?” asked Mrs. Bennet.",
            "“Gone to town,” said Elizabeth.",
            "“How tiresome,” said Mrs. Bennet."
        )
        val text = buildList {
            add(ReaderText.Chapter(title = "Chapter 1", nested = false))
            chapterOne.forEach { add(ReaderText.Text(AnnotatedString(it))) }
            add(ReaderText.Chapter(title = "Chapter 2", nested = false))
            chapterTwo.forEach { add(ReaderText.Text(AnnotatedString(it))) }
        }

        val context = AnalysisContext(Book.default.copy(id = 1, title = "Test"), db, repositoryFor(text))
        val preferences = TtsPreferences(app)
        val analyzers = CharacterAnalyzerProvider(app, preferences, CustomModelStore(app), ComputeReports())

        ChapterDetectionStage().run(context) {}
        CharacterExtractionStage(analyzers, preferences).run(context) {}

        val cast = db.novelEntityDao.getEntitiesOfType(1, "CHARACTER").associateBy { it.name }
        assertTrue("Mr Darcy missing from ${cast.keys}", "Mr Darcy" in cast)
        assertTrue("Mrs Bennet missing from ${cast.keys}", "Mrs Bennet" in cast)
        assertFalse("a bare title became a character", "Mr" in cast || "Mrs" in cast)

        val elizabeth = cast.getValue("Elizabeth")
        assertEquals(0, elizabeth.firstChapterIndex)
        assertEquals(1, elizabeth.lastChapterIndex)
        assertEquals(1, cast.getValue("Mrs Bennet").firstChapterIndex)
    }

    private fun repositoryFor(text: List<ReaderText>): BookRepository {
        val unsupported = Proxy.newProxyInstance(
            BookRepository::class.java.classLoader,
            arrayOf(BookRepository::class.java)
        ) { _, method, _ -> throw UnsupportedOperationException(method.name) } as BookRepository
        return object : BookRepository by unsupported {
            override suspend fun getText(bookId: Int): Result<List<ReaderText>> = Result.success(text)
        }
    }
}
