/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterResumeTest {

    @Test
    fun everythingPendingWhenNothingDone() {
        val statuses = listOf("PENDING", "PENDING", "PENDING")
        assertEquals(0, ChapterResume.nextPendingIndex(statuses))
        assertEquals(0, ChapterResume.countComplete(statuses))
    }

    @Test
    fun skipsLeadingCompletedChapters() {
        val statuses = listOf("COMPLETE", "COMPLETE", "PENDING", "PENDING")
        assertEquals(2, ChapterResume.nextPendingIndex(statuses))
        assertEquals(2, ChapterResume.countComplete(statuses))
    }

    @Test
    fun orphanedGeneratingChapterIsRenderedAgain() {
        // A process died mid-chapter-3: it must be re-done, not skipped.
        val statuses = listOf("COMPLETE", "COMPLETE", "GENERATING", "PENDING")
        assertEquals(2, ChapterResume.nextPendingIndex(statuses))
    }

    @Test
    fun failedChapterIsRetried() {
        val statuses = listOf("COMPLETE", "FAILED")
        assertEquals(1, ChapterResume.nextPendingIndex(statuses))
        assertFalse(ChapterResume.isComplete("FAILED"))
    }

    @Test
    fun nothingLeftWhenAllComplete() {
        val statuses = listOf("COMPLETE", "COMPLETE")
        assertNull(ChapterResume.nextPendingIndex(statuses))
        assertEquals(2, ChapterResume.countComplete(statuses))
    }

    @Test
    fun completeIsNeverRolledBack() {
        // Even a row the generator itself marks COMPLETE stays done on resume.
        assertTrue(ChapterResume.isComplete("COMPLETE"))
        assertFalse(ChapterResume.isComplete("GENERATING"))
        assertFalse(ChapterResume.isComplete("PENDING"))
        assertFalse(ChapterResume.isComplete("FAILED"))
    }
}