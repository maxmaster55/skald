/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.source

import com.skald.domain.model.source.OnlineBook
import com.skald.domain.model.source.OnlineChapter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * SpecSource.chapterContent is called from Main (the catalog sheet). Its
 * blocking fetch must hop off the caller's thread, or Android throws
 * NetworkOnMainThreadException and every chapter "fails".
 */
class SpecSourceDispatcherTest {

    private class RecordingSource : SpecSource(
        SiteConfig(id = "spec-test", name = "Spec Test", baseUrl = "https://example.invalid"),
        ParserSpec(popularPath = "/", searchPath = "/?q={query}", listItem = "a", chapterItem = "li", content = listOf("p"))
    ) {
        var fetchThread: Thread? = null

        override suspend fun fetchChapterText(url: String): String {
            fetchThread = Thread.currentThread()
            return "text of $url"
        }
    }

    @Test
    fun `chapter fetch runs off the calling thread`() {
        val source = RecordingSource()
        val caller = Thread.currentThread()

        val text = runBlocking {
            source.chapterContent(
                OnlineBook("spec-test", "b", "Book", "Author", null, "https://example.invalid/b"),
                OnlineChapter(index = 0, title = "One", url = "https://example.invalid/b/1")
            ).getOrThrow()
        }

        assertEquals("text of https://example.invalid/b/1", text)
        assertNotEquals(caller, source.fetchThread)
    }
}
