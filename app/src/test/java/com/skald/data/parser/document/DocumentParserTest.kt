/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.parser.document

import android.app.Application
import com.skald.data.di.AppModule
import com.skald.domain.model.reader.ReaderText
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DocumentParserTest {

    private val parser = DocumentParser(MarkdownParser(AppModule.provideCommonmarkParser()))

    private fun parse(html: String, includeChapter: Boolean) = runBlocking {
        parser.parseDocument(Jsoup.parse(html), includeChapter = includeChapter)
    }

    private fun texts(entries: List<ReaderText>) =
        entries.filterIsInstance<ReaderText.Text>().map { it.line.text }

    @Test
    fun `heading without whitespace before the paragraph becomes the chapter title alone`() {
        val entries = parse(
            "<html><body><h2>Chapter 2</h2><p>Mr. Bennet was among the earliest.</p></body></html>",
            includeChapter = true
        )
        assertEquals("Chapter 2", (entries.first() as ReaderText.Chapter).title)
        assertEquals(listOf("Mr. Bennet was among the earliest."), texts(entries))
    }

    @Test
    fun `heading is not glued to the next paragraph when the chapter title comes from the toc`() {
        val entries = parse(
            "<html><body><h2>Chapter 2</h2><p>Mr. Bennet was among the earliest.</p></body></html>",
            includeChapter = false
        )
        assertEquals(listOf("Chapter 2", "Mr. Bennet was among the earliest."), texts(entries))
    }
}
