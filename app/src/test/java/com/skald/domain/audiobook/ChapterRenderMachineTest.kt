/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

import com.skald.domain.audiobook.ChapterRenderEvent.Finished
import com.skald.domain.audiobook.ChapterRenderEvent.SentenceFailed
import com.skald.domain.audiobook.ChapterRenderEvent.SentenceRendered
import org.junit.Assert.assertEquals
import org.junit.Test

class ChapterRenderMachineTest {

    private fun run(vararg events: ChapterRenderEvent): ChapterRender =
        events.fold(ChapterRender.Rendering() as ChapterRender, ChapterRenderMachine::reduce)

    @Test
    fun `clean chapter renders`() {
        assertEquals(ChapterRender.Rendered(30), run(SentenceRendered(10), SentenceRendered(20), Finished))
    }

    @Test
    fun `one bad sentence does not kill the chapter`() {
        assertEquals(
            ChapterRender.Rendered(30),
            run(SentenceRendered(10), SentenceFailed(true), SentenceRendered(10), SentenceRendered(10), Finished)
        )
    }

    @Test
    fun `chapter with zero samples is never complete`() {
        assertEquals(ChapterRender.Failed(ChapterFailure.NO_AUDIO), run(Finished))
        assertEquals(
            ChapterRender.Failed(ChapterFailure.NO_AUDIO),
            run(SentenceRendered(0), SentenceFailed(true), SentenceRendered(0), Finished)
        )
    }

    @Test
    fun `unloaded engine fails the chapter at once`() {
        assertEquals(
            ChapterRender.Failed(ChapterFailure.ENGINE_UNLOADED),
            run(SentenceRendered(10), SentenceFailed(engineReady = false), SentenceRendered(10))
        )
    }

    @Test
    fun `consecutive failures fail the chapter`() {
        val failures = Array<ChapterRenderEvent>(ChapterRenderMachine.MAX_CONSECUTIVE_FAILURES) { SentenceFailed(true) }
        assertEquals(ChapterRender.Failed(ChapterFailure.REPEATED_FAILURES), run(SentenceRendered(10), *failures))
    }

    @Test
    fun `mostly failed chapter fails`() {
        val f = SentenceFailed(true)
        val r = SentenceRendered(5)
        assertEquals(ChapterRender.Failed(ChapterFailure.MOSTLY_FAILED), run(f, r, f, f, r, f, f, Finished))
    }
}
