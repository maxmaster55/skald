/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

import androidx.compose.runtime.Immutable
import android.net.Uri

/** What a media player is doing, in terms the audiobook card and the shade care about. */
enum class AudiobookPlaybackStatus { LOADING, PLAYING, PAUSED, STOPPED, ERROR }

/**
 * The playable state of a generated audiobook, published by the playback
 * controller for any surface (the card, the notification, the lock screen).
 */
@Immutable
data class AudiobookPlaybackState(
    val bookId: Int = -1,
    val chapterIndex: Int = 0,
    val chapterCount: Int = 0,
    val status: AudiobookPlaybackStatus = AudiobookPlaybackStatus.STOPPED,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val speed: Float = 1f,
    val bookTitle: String = "",
    val chapterTitle: String = "",
    val coverUri: Uri? = null,
    /** Why playback failed; set only with [AudiobookPlaybackStatus.ERROR]. */
    val errorMessage: String? = null
) {
    val isPlaying: Boolean get() = status == AudiobookPlaybackStatus.PLAYING
    val isActive: Boolean get() = status != AudiobookPlaybackStatus.STOPPED

    /** 0..1 through the current chapter. */
    val chapterFraction: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}