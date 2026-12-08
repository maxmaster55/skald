/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader.narration

import com.skald.data.tts.playback.NarrationState
import org.junit.Assert.assertEquals
import org.junit.Test

class NarrateFromActionTest {

    @Test
    fun `seeks inside this book's session`() {
        assertEquals(NarrateFromAction.SEEK, narrateFromAction(NarrationState(total = 12, bookId = 7), 7))
    }

    @Test
    fun `another book's session starts this book instead of seeking it`() {
        assertEquals(NarrateFromAction.LISTEN, narrateFromAction(NarrationState(total = 12, bookId = 3), 7))
    }

    @Test
    fun `nothing loaded starts a session`() {
        assertEquals(NarrateFromAction.LISTEN, narrateFromAction(NarrationState(), 7))
    }
}
