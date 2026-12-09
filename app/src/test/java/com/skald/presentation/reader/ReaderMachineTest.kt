/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.reader

import com.skald.core.ui.UIText
import com.skald.presentation.reader.ReaderLoadEvent.Failed
import com.skald.presentation.reader.ReaderLoadEvent.Finished
import com.skald.presentation.reader.ReaderLoadEvent.Open
import com.skald.presentation.reader.ReaderLoadEvent.BackToSaved
import com.skald.presentation.reader.ReaderLoadEvent.ChapterFailed
import com.skald.presentation.reader.ReaderLoadEvent.ChapterFetched
import com.skald.presentation.reader.ReaderLoadEvent.FetchChapter
import com.skald.presentation.reader.ReaderLoadEvent.LeftEnd
import com.skald.presentation.reader.ReaderLoadEvent.Positioned
import com.skald.presentation.reader.ReaderLoadEvent.ReachedEnd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderMachineTest {

    private val err = UIText.StringValue("bad epub")
    private val all = listOf(ReaderPhase.Loading, ReaderPhase.Reading, ReaderPhase.Empty, ReaderPhase.Error(err))

    private fun step(phase: ReaderPhase, event: ReaderLoadEvent) = ReaderMachine.reduce(phase, event)

    @Test
    fun `open always restarts loading`() {
        all.forEach { assertEquals(ReaderPhase.Loading, step(it, Open).state) }
    }

    @Test
    fun `positioned moves loading to reading and is idempotent`() {
        assertEquals(ReaderPhase.Reading, step(ReaderPhase.Loading, Positioned).state)
        assertEquals(ReaderPhase.Reading, step(ReaderPhase.Reading, Positioned).state)
    }

    @Test
    fun `positioned cannot revive a dead book`() {
        assertEquals(ReaderPhase.Empty, step(ReaderPhase.Empty, Positioned).state)
        assertEquals(ReaderPhase.Error(err), step(ReaderPhase.Error(err), Positioned).state)
    }

    @Test
    fun `finished with no text while loading is empty and shows bars`() {
        val t = step(ReaderPhase.Loading, Finished(receivedAny = false))
        assertEquals(ReaderPhase.Empty, t.state)
        assertEquals(listOf(ReaderLoadEffect.ShowSystemBars), t.effects)
    }

    @Test
    fun `finished with text changes nothing`() {
        all.forEach {
            val t = step(it, Finished(receivedAny = true))
            assertEquals(it, t.state)
            assertTrue(t.effects.isEmpty())
        }
    }

    @Test
    fun `failure while loading or reading is an error with bars shown`() {
        listOf(ReaderPhase.Loading, ReaderPhase.Reading).forEach {
            val t = step(it, Failed(err))
            assertEquals(ReaderPhase.Error(err), t.state)
            assertEquals(listOf(ReaderLoadEffect.ShowSystemBars), t.effects)
        }
    }

    @Test
    fun `a second failure keeps the first error`() {
        val other = UIText.StringValue("later")
        assertEquals(ReaderPhase.Error(err), step(ReaderPhase.Error(err), Failed(other)).state)
        assertEquals(ReaderPhase.Empty, step(ReaderPhase.Empty, Failed(other)).state)
    }

    @Test
    fun `invariant - progress is only tracked while reading`() {
        all.forEach { assertEquals(it == ReaderPhase.Reading, it.isReading) }
        assertTrue(ReaderPhase.Loading.isLoading)
    }

    private val net = UIText.StringValue("503 Service Unavailable")
    private val fetching = ReaderPhase.FetchingChapter(413)
    private val chapterError = ReaderPhase.ChapterError(413, net)
    private val online = listOf(ReaderPhase.EndOfAvailable, fetching, chapterError)

    @Test
    fun `reaching the end of saved text while reading shows the end card`() {
        val t = step(ReaderPhase.Reading, ReachedEnd)
        assertEquals(ReaderPhase.EndOfAvailable, t.state)
        assertTrue(t.effects.isEmpty())
    }

    @Test
    fun `reaching the end outside reading changes nothing`() {
        (all - ReaderPhase.Reading + online).forEach { assertEquals(it, step(it, ReachedEnd).state) }
    }

    @Test
    fun `scrolling back up leaves the end card and dismisses a chapter error`() {
        assertEquals(ReaderPhase.Reading, step(ReaderPhase.EndOfAvailable, LeftEnd).state)
        assertEquals(ReaderPhase.Reading, step(chapterError, LeftEnd).state)
        assertEquals(fetching, step(fetching, LeftEnd).state)
        assertEquals(ReaderPhase.Loading, step(ReaderPhase.Loading, LeftEnd).state)
    }

    @Test
    fun `fetching the next chapter starts one download`() {
        listOf(ReaderPhase.EndOfAvailable, chapterError).forEach {
            val t = step(it, FetchChapter(413))
            assertEquals(fetching, t.state)
            assertEquals(listOf(ReaderLoadEffect.DownloadChapter(413)), t.effects)
        }
    }

    @Test
    fun `a fetch is ignored unless the end card or its error is showing`() {
        (all + fetching).forEach {
            val t = step(it, FetchChapter(414))
            assertEquals(it, t.state)
            assertTrue(t.effects.isEmpty())
        }
    }

    @Test
    fun `a fetched chapter reopens the book at that chapter`() {
        val t = step(fetching, ChapterFetched)
        assertEquals(ReaderPhase.Loading, t.state)
        assertEquals(listOf(ReaderLoadEffect.ReopenAt(413)), t.effects)
        (all + ReaderPhase.EndOfAvailable + chapterError).forEach {
            assertEquals(it, step(it, ChapterFetched).state)
        }
    }

    @Test
    fun `a failed fetch is a chapter error, not a dead book`() {
        val t = step(fetching, ChapterFailed(413, net))
        assertEquals(chapterError, t.state)
        assertTrue(t.effects.isEmpty())
        assertTrue(t.state.showsText)
    }

    @Test
    fun `a stale failure for another chapter changes nothing`() {
        assertEquals(fetching, step(fetching, ChapterFailed(412, net)).state)
        assertEquals(ReaderPhase.Reading, step(ReaderPhase.Reading, ChapterFailed(413, net)).state)
    }

    @Test
    fun `back to the saved chapter resumes reading`() {
        assertEquals(ReaderPhase.Reading, step(chapterError, BackToSaved).state)
        (all + ReaderPhase.EndOfAvailable + fetching).forEach { assertEquals(it, step(it, BackToSaved).state) }
    }

    @Test
    fun `positioned never leaves the online states`() {
        online.forEach { assertEquals(it, step(it, Positioned).state) }
    }

    @Test
    fun `a book failure at the end card is a book error`() {
        assertEquals(ReaderPhase.Error(err), step(ReaderPhase.EndOfAvailable, Failed(err)).state)
        assertEquals(chapterError, step(chapterError, Failed(err)).state)
    }

    @Test
    fun `invariant - progress is tracked at the end card, text shows in every non-dead phase`() {
        assertTrue(ReaderPhase.EndOfAvailable.isReading)
        listOf(fetching, chapterError).forEach { assertTrue(!it.isReading) }
        (all + online).forEach {
            assertEquals(it !is ReaderPhase.Error && it != ReaderPhase.Empty, it.showsText)
        }
    }
}
