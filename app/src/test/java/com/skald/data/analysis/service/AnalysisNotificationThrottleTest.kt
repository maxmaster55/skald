/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.service

import com.skald.domain.model.analysis.AnalysisProgress
import com.skald.domain.model.analysis.AnalysisStage
import com.skald.domain.model.analysis.AnalysisStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnalysisNotificationThrottleTest {

    private val throttle = AnalysisNotificationThrottle(minIntervalMillis = 1_000L)

    @Test
    fun `first update is immediate and duplicates are ignored`() {
        val progress = progress(percentItems = 10)

        assertEquals(AnalysisNotificationThrottle.Decision.Immediate, throttle.offer(progress, 100L))
        assertEquals(AnalysisNotificationThrottle.Decision.Ignore, throttle.offer(progress, 200L))
    }

    @Test
    fun `burst is coalesced and scheduled delivery uses newest meaningful update`() {
        throttle.offer(progress(percentItems = 10), 100L)

        assertEquals(
            AnalysisNotificationThrottle.Decision.Schedule(900L, token = 1L),
            throttle.offer(progress(percentItems = 20), 200L)
        )
        assertEquals(
            AnalysisNotificationThrottle.Decision.Ignore,
            throttle.offer(progress(percentItems = 30, currentItem = "Chapter 3"), 300L)
        )

        assertEquals(
            progress(percentItems = 30, currentItem = "Chapter 3"),
            throttle.consumeScheduled(token = 1L, nowMillis = 1_100L)
        )
        assertNull(throttle.consumeScheduled(token = 1L, nowMillis = 1_101L))
    }

    @Test
    fun `changes that do not alter visible percent or item are ignored`() {
        val initial = progress(percentItems = 10, totalItems = 1_000)
        val sameVisibleProgress = progress(percentItems = 11, totalItems = 1_000)

        throttle.offer(initial, 100L)

        assertEquals(
            AnalysisNotificationThrottle.Decision.Ignore,
            throttle.offer(sameVisibleProgress, 200L)
        )
    }

    @Test
    fun `done and failed bypass interval and invalidate pending delivery`() {
        throttle.offer(progress(percentItems = 10), 100L)
        throttle.offer(progress(percentItems = 20), 200L)

        val done = progress(
            percentItems = 100,
            stage = AnalysisStage.COMPLETE,
            status = AnalysisStatus.DONE
        )
        assertEquals(AnalysisNotificationThrottle.Decision.Immediate, throttle.offer(done, 300L))
        assertNull(throttle.consumeScheduled(token = 1L, nowMillis = 1_000L))

        val failed = progress(percentItems = 50, status = AnalysisStatus.FAILED)
        assertEquals(AnalysisNotificationThrottle.Decision.Immediate, throttle.offer(failed, 400L))
    }

    @Test
    fun `reset discards pending work and allows next analysis immediately`() {
        throttle.offer(progress(percentItems = 10), 100L)
        throttle.offer(progress(percentItems = 20), 200L)

        throttle.reset()

        assertNull(throttle.consumeScheduled(token = 1L, nowMillis = 1_000L))
        assertEquals(
            AnalysisNotificationThrottle.Decision.Immediate,
            throttle.offer(progress(bookId = 2, percentItems = 1), 300L)
        )
    }

    @Test
    fun `stale timer cannot consume a newer schedule`() {
        throttle.offer(progress(percentItems = 10), 100L)
        val oldSchedule = throttle.offer(progress(percentItems = 20), 200L)
            as AnalysisNotificationThrottle.Decision.Schedule
        throttle.offer(
            progress(
                percentItems = 100,
                stage = AnalysisStage.COMPLETE,
                status = AnalysisStatus.DONE
            ),
            300L
        )
        val newSchedule = throttle.offer(progress(bookId = 2, percentItems = 1), 400L)
            as AnalysisNotificationThrottle.Decision.Schedule

        assertNull(throttle.consumeScheduled(oldSchedule.token, 1_100L))
        assertEquals(
            progress(bookId = 2, percentItems = 1),
            throttle.consumeScheduled(newSchedule.token, 1_300L)
        )
    }

    private fun progress(
        bookId: Int = 1,
        percentItems: Int,
        totalItems: Int = 100,
        currentItem: String? = null,
        stage: AnalysisStage = AnalysisStage.EMBEDDING,
        status: AnalysisStatus = AnalysisStatus.RUNNING
    ) = AnalysisProgress(
        bookId = bookId,
        stage = stage,
        status = status,
        completedItems = percentItems,
        totalItems = totalItems,
        currentItem = currentItem
    )
}
