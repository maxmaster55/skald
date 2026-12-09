package com.skald.presentation.book_info

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineChaptersMachineTest {

    @Test
    fun `the service batch drives the phase`() {
        val running = ChapterDownloadMachine.reduce(DownloadPhase.Idle, DownloadEvent.ServiceChanged(7, true)).state
        assertEquals(DownloadPhase.Running(7), running)
        assertEquals(7, OnlineChaptersState(download = running).busy)
        assertTrue(OnlineChaptersState(download = running).downloading)
        assertEquals(DownloadPhase.Idle, ChapterDownloadMachine.reduce(running, DownloadEvent.ServiceChanged(null, false)).state)
    }

    @Test
    fun `a tap starts a batch only when idle and non-empty`() {
        assertEquals(
            listOf(DownloadEffect.Start(listOf(3, 4))),
            ChapterDownloadMachine.reduce(DownloadPhase.Idle, DownloadEvent.Tapped(listOf(3, 4))).effects
        )
        assertTrue(ChapterDownloadMachine.reduce(DownloadPhase.Idle, DownloadEvent.Tapped(emptyList())).effects.isEmpty())
        val running = DownloadPhase.Running(null)
        val t = ChapterDownloadMachine.reduce(running, DownloadEvent.Tapped(listOf(1)))
        assertEquals(running, t.state)
        assertTrue(t.effects.isEmpty())
    }
}
