/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.playback

import android.net.Uri
import androidx.compose.runtime.Immutable
import com.skald.domain.tts.narration.Speaker

/**
 * The chosen voice stopped and narration moved to [active] so the listener keeps
 * their place. [detail] is the raw engine message, shown only behind "Details".
 */
@Immutable
data class VoiceFallback(
    val failed: com.skald.domain.tts.TtsEngineId,
    val active: com.skald.domain.tts.TtsEngineId,
    val detail: String?
)

/** What the player is doing, for the UI and the notification. */
enum class NarrationStatus { IDLE, PREPARING, PLAYING, PAUSED, ENDED, ERROR }

/**
 * Everything any surface needs to render playback — the mini bar, the full
 * player, the media session and the notification all read this one object.
 *
 * It carries the media metadata (book, chapter, artwork, position, duration,
 * speed) alongside the synthesis detail (current sentence, speaker) because the
 * two have different audiences: the notification and lock screen want the former
 * and must never show the latter, while the reader wants both.
 */
@Immutable
data class NarrationState(
    val status: NarrationStatus = NarrationStatus.IDLE,

    /**
     * Index into the utterance list whose audio is currently being synthesized.
     * Synthesis runs ahead of the speaker, so this leads [audibleIndex].
     */
    val index: Int = 0,
    val total: Int = 0,
    /** Who is speaking the current sentence, for highlighting and the cast UI. */
    val speaker: Speaker? = null,
    /** The sentence being spoken. Reader-facing only — never put in the shade. */
    val text: String = "",
    /**
     * Index of the utterance whose audio is actually audible right now, derived
     * from the audio track's playback head rather than the synthesis position.
     * -1 until audio has really started (the engine takes a moment to begin),
     * which keeps the reader highlight glued to the voice instead of leading it.
     */
    val audibleIndex: Int = -1,
    /**
     * Index of the [com.skald.domain.model.reader.ReaderText] block the current
     * utterance came from, so the reader can overlay the paragraph being read.
     * -1 while nothing is playing.
     */
    val readingBlockIndex: Int = -1,

    /* ---- media metadata ---- */

    val bookId: Int = -1,
    val bookTitle: String = "",
    val author: String = "",
    val chapterTitle: String = "",
    val chapterIndex: Int = -1,
    val chapterCount: Int = 0,
    /** All chapter titles, for a chapter picker in the full player. */
    val chapterTitles: List<String> = emptyList(),
    val coverUri: Uri? = null,

    /**
     * Elapsed and total playback time in milliseconds.
     *
     * Live TTS has no file to measure, so these are not the same kind of number
     * as a media player's: [positionMs] is measured from audio actually pushed
     * through the track, while [durationMs] is an estimate from how much text is
     * left. Both are monotonic and consistent with each other, which is what a
     * progress bar and a remaining-time label need.
     */
    val positionMs: Long = 0,
    val durationMs: Long = 0,

    val speed: Float = 1f,

    /** Error message if status is ERROR, null otherwise. */
    val errorMessage: String? = null,

    /**
     * Set while narration continues on a stand-in voice because the chosen one
     * failed mid-book. Null on the chosen voice.
     */
    val fallback: VoiceFallback? = null
) {
    val isActive: Boolean
        get() = status == NarrationStatus.PLAYING ||
            status == NarrationStatus.PAUSED ||
            status == NarrationStatus.PREPARING

    val isPlaying: Boolean get() = status == NarrationStatus.PLAYING

    /** 0..1 through the book. Falls back to sentence count before timing exists. */
    val progress: Float
        get() = when {
            durationMs > 0 -> (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
            total > 0 -> (index.toFloat() / total).coerceIn(0f, 1f)
            else -> 0f
        }

    val remainingMs: Long get() = (durationMs - positionMs).coerceAtLeast(0)
}
