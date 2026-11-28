/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import com.skald.domain.repository.HistoryRepository
import kotlinx.coroutines.runBlocking

/**
 * `reading_stats` over the reading history. History stores book opens
 * (millisecond timestamps), so widgets estimate time and streaks from them.
 */
class RepositoryPluginActivityAccess(private val history: HistoryRepository) : PluginActivityAccess {

    override fun readingEvents(sinceEpochSec: Long): List<PluginReadingEvent> = runBlocking {
        history.getHistory().getOrDefault(emptyList())
            .asSequence()
            .map { PluginReadingEvent(it.book.id, it.book.title, it.time / 1000, it.book.progress) }
            .filter { it.time >= sinceEpochSec }
            .sortedBy { it.time }
            .toList()
    }
}
