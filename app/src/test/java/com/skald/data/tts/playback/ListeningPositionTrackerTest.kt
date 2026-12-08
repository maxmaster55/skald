package com.skald.data.tts.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListeningPositionTrackerTest {

    private var clock = 0L
    private val tracker = ListeningPositionTracker(now = { clock }, intervalMs = 10_000)

    private fun at(block: Int, chapter: Int = 0, book: Int = 1) =
        ListeningPosition(bookId = book, blockIndex = block, chapterIndex = chapter, progress = block / 100f)

    @Test
    fun firstAudibleBlockIsSavedAtOnce() {
        assertEquals(at(3), tracker.onUpdate(at(3), playing = true))
    }

    @Test
    fun blockChangesWithinIntervalAreThrottled() {
        tracker.onUpdate(at(3), playing = true)
        clock = 4_000
        assertNull(tracker.onUpdate(at(4), playing = true))
        clock = 9_999
        assertNull(tracker.onUpdate(at(5), playing = true))
        clock = 10_000
        assertEquals(at(6), tracker.onUpdate(at(6), playing = true))
    }

    @Test
    fun chapterChangeIsSavedAtOnce() {
        tracker.onUpdate(at(3), playing = true)
        clock = 1_000
        assertEquals(at(40, chapter = 1), tracker.onUpdate(at(40, chapter = 1), playing = true))
    }

    @Test
    fun pauseSavesTheLastAudibleBlockEvenWhenNothingIsAudibleNow() {
        tracker.onUpdate(at(3), playing = true)
        clock = 2_000
        tracker.onUpdate(at(7), playing = true)
        assertEquals(at(7), tracker.onUpdate(null, playing = false))
    }

    @Test
    fun stopWhileBackgroundedFlushesTheLastNarratedBlock() {
        tracker.onUpdate(at(3), playing = true)
        clock = 5_000
        tracker.onUpdate(at(9), playing = true)
        assertEquals(at(9), tracker.flush())
        assertNull(tracker.flush())
    }

    @Test
    fun alreadySavedPositionIsNotWrittenAgain() {
        tracker.onUpdate(at(3), playing = true)
        assertNull(tracker.onUpdate(at(3), playing = false))
        assertNull(tracker.flush())
    }
}
