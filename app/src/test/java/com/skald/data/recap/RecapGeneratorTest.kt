/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.recap

import android.app.Application
import androidx.compose.ui.text.AnnotatedString
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.skald.data.compute.ComputeReports
import com.skald.data.llm.OnDeviceLlm
import com.skald.data.local.room.BookDatabase
import com.skald.data.models.CustomModelStore
import com.skald.data.tts.CharacterAnalyzerProvider
import com.skald.data.tts.TtsPreferences
import com.skald.domain.model.reader.ReaderText
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The recap without a model installed, as on a fresh install. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RecapGeneratorTest {

    private lateinit var db: BookDatabase
    private lateinit var generator: RecapGenerator

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(app, BookDatabase::class.java).allowMainThreadQueries().build()
        val preferences = TtsPreferences(app)
        val analyzers = CharacterAnalyzerProvider(app, preferences, CustomModelStore(app), ComputeReports())
        generator = RecapGenerator(app, db, OnDeviceLlm(app, analyzers, preferences))
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `last read time round-trips per book`() = runBlocking {
        assertNull(generator.lastReadAt(7))
        generator.markRead(7, now = 1_000L)
        assertEquals(1_000L, generator.lastReadAt(7))
        assertNull(generator.lastReadAt(8))
    }

    @Test
    fun `without a model the recap is where the reader left off, and nothing after`() = runBlocking {
        val text = listOf(
            ReaderText.Chapter(title = "Chapter 3", nested = false),
            ReaderText.Text(AnnotatedString("Ann hid the letter.")),
            ReaderText.Text(AnnotatedString("Ben found it anyway.")),
            ReaderText.Text(AnnotatedString("The letter was a forgery."))
        )

        val recap = generator.recap(bookId = 1, bookTitle = "Test", text = text, position = 2)

        assertFalse(recap.summarised)
        assertEquals("", recap.text)
        assertEquals("Chapter 3", recap.chapterTitle)
        assertTrue(recap.leftOff.contains("Ben found it anyway."))
        assertFalse("spoiler leaked", recap.leftOff.contains("forgery"))
    }
}
