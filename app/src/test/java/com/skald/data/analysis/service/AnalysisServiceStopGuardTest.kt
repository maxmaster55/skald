/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisServiceStopGuardTest {

    @Test
    fun `work and command handoffs prevent an idle stop candidate`() {
        val guard = AnalysisServiceStopGuard()
        guard.startCommandBegan(7)

        assertNull(guard.stopCandidate(hasCurrentBook = false, hasPendingBooks = false))

        guard.resumeBegan()
        guard.startCommandFinished()
        assertNull(guard.stopCandidate(hasCurrentBook = false, hasPendingBooks = false))

        guard.resumeFinished()
        assertNull(guard.stopCandidate(hasCurrentBook = true, hasPendingBooks = false))
        assertNull(guard.stopCandidate(hasCurrentBook = false, hasPendingBooks = true))
        assertEquals(7, guard.stopCandidate(hasCurrentBook = false, hasPendingBooks = false))
    }

    @Test
    fun `newer start invalidates an older stop candidate`() {
        val guard = AnalysisServiceStopGuard()
        guard.startCommandBegan(7)
        guard.startCommandFinished()
        val oldCandidate = guard.stopCandidate(false, false)!!

        guard.startCommandBegan(8)
        guard.startCommandFinished()

        assertFalse(guard.canFinalizeStop(oldCandidate, false, false))
        assertTrue(guard.canFinalizeStop(8, false, false))
    }

    @Test
    fun `work claimed after candidate prevents finalization`() {
        val guard = AnalysisServiceStopGuard()
        guard.startCommandBegan(3)
        guard.startCommandFinished()
        val candidate = guard.stopCandidate(false, false)!!

        assertFalse(guard.canFinalizeStop(candidate, true, false))
        assertFalse(guard.canFinalizeStop(candidate, false, true))
    }
}
