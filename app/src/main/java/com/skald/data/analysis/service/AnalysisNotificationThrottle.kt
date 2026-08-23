/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.service

import com.skald.domain.model.analysis.AnalysisProgress
import com.skald.domain.model.analysis.AnalysisStatus

/**
 * Coalesces frequent analysis progress into launcher/system notification updates.
 *
 * The in-process progress flow is intentionally not throttled. This policy only
 * protects NotificationManager/system_server from hundreds of Binder calls while
 * retaining the newest meaningful update for a trailing delivery.
 */
internal class AnalysisNotificationThrottle(
    private val minIntervalMillis: Long = DEFAULT_INTERVAL_MILLIS
) {

    init {
        require(minIntervalMillis > 0L)
    }

    internal sealed interface Decision {
        data object Immediate : Decision
        data class Schedule(val delayMillis: Long, val token: Long) : Decision
        data object Ignore : Decision
    }

    private data class Key(
        val bookId: Int,
        val stage: String,
        val status: AnalysisStatus,
        val percent: Int,
        val currentItem: String?,
        val error: String?
    )

    private var lastPosted: Key? = null
    private var lastPostedAt: Long? = null
    private var pending: AnalysisProgress? = null
    private var nextToken = 0L
    private var scheduledToken: Long? = null

    /** Offers an update at a monotonic [nowMillis]. */
    @Synchronized
    fun offer(progress: AnalysisProgress, nowMillis: Long): Decision {
        val key = progress.notificationKey()
        if (key == lastPosted || key == pending?.notificationKey()) return Decision.Ignore

        if (progress.status == AnalysisStatus.DONE || progress.status == AnalysisStatus.FAILED) {
            pending = null
            scheduledToken = null
            markPosted(key, nowMillis)
            return Decision.Immediate
        }

        val previousAt = lastPostedAt
        val elapsed = previousAt?.let { nowMillis - it }
        if (previousAt == null || elapsed == null || elapsed < 0L || elapsed >= minIntervalMillis) {
            pending = null
            scheduledToken = null
            markPosted(key, nowMillis)
            return Decision.Immediate
        }

        pending = progress
        if (scheduledToken != null) return Decision.Ignore

        val token = ++nextToken
        scheduledToken = token
        return Decision.Schedule(
            delayMillis = (minIntervalMillis - elapsed).coerceAtLeast(1L),
            token = token
        )
    }

    /** Returns the newest coalesced update when the scheduled interval expires. */
    @Synchronized
    fun consumeScheduled(token: Long, nowMillis: Long): AnalysisProgress? {
        if (token != scheduledToken) return null
        scheduledToken = null
        val progress = pending ?: return null
        pending = null
        val key = progress.notificationKey()
        if (key == lastPosted) return null
        markPosted(key, nowMillis)
        return progress
    }

    /** Drops a queued RUNNING update when analysis is cancelled or the service stops. */
    @Synchronized
    fun reset() {
        lastPosted = null
        lastPostedAt = null
        pending = null
        scheduledToken = null
    }

    private fun markPosted(key: Key, nowMillis: Long) {
        lastPosted = key
        lastPostedAt = nowMillis
    }

    private fun AnalysisProgress.notificationKey(): Key = Key(
        bookId = bookId,
        stage = stage.name,
        status = status,
        percent = percent,
        currentItem = currentItem,
        error = error
    )

    private companion object {
        const val DEFAULT_INTERVAL_MILLIS = 1_000L
    }
}
