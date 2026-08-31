/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.room

/** One lightweight, joined row for the top-level audiobook library. */
data class AudiobookLibraryRow(
    val audiobookId: Long,
    val bookId: Int,
    val title: String,
    val author: String,
    val coverUri: String?,
    val status: String,
    val progress: Float,
    val durationMs: Long,
    val error: String?,
    val updatedAt: Long,
    val chapterCount: Int,
    val completedChapters: Int
)
