/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.service

/**
 * Pure state used to decide whether a started service may safely stop.
 *
 * Access is serialized by NovelAnalysisService.queueLock. Tracking start-command
 * and resume-query handoffs closes the otherwise-empty gaps before they publish
 * queue work.
 */
internal class AnalysisServiceStopGuard {
    private var latestStartId = 0
    private var startsInFlight = 0
    private var resumesInFlight = 0

    fun startCommandBegan(startId: Int) {
        latestStartId = startId
        startsInFlight++
    }

    fun startCommandFinished() {
        check(startsInFlight > 0)
        startsInFlight--
    }

    fun resumeBegan() {
        resumesInFlight++
    }

    fun resumeFinished() {
        check(resumesInFlight > 0)
        resumesInFlight--
    }

    fun stopCandidate(hasCurrentBook: Boolean, hasPendingBooks: Boolean): Int? =
        latestStartId.takeIf {
            it > 0 && !hasCurrentBook && !hasPendingBooks &&
                startsInFlight == 0 && resumesInFlight == 0
        }

    fun canFinalizeStop(
        candidateStartId: Int,
        hasCurrentBook: Boolean,
        hasPendingBooks: Boolean
    ): Boolean = candidateStartId == latestStartId &&
        !hasCurrentBook && !hasPendingBooks &&
        startsInFlight == 0 && resumesInFlight == 0
}
