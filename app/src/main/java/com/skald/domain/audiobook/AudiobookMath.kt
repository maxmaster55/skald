/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

/**
 * The estimates generation and playback both rely on.
 *
 * Speech rate and byte cost are deliberately shared constants rather than each
 * caller inventing its own, so the "will take ~X MB" prompt, the live progress
 * bar and the finished size all agree. Actual durations overwrite the estimates
 * as each chapter completes.
 */
object AudiobookMath {

    /**
     * Average speech rate at 1.0x, in characters per second. The same figure
     * [com.skald.data.tts.playback.NarrationPlayer] uses for the live position
     * estimate, so a book estimated before rendering matches one estimated
     * during live playback.
     */
    const val CHARS_PER_SECOND = 14f

    /** 16-bit mono PCM, the format generated chapters are written as. */
    const val BYTES_PER_SAMPLE = 2

    /** Estimated duration of [chars] of prose spoken at [speed]. */
    fun estimateDurationMs(chars: Long, speed: Float = 1f): Long {
        if (chars <= 0) return 0
        val effective = CHARS_PER_SECOND * speed.coerceAtLeast(0.1f)
        return ((chars / effective) * 1000L).toLong()
    }

    /** Estimated file size of [durationMs] of 16-bit mono audio at [sampleRate]. */
    fun estimateBytes(durationMs: Long, sampleRate: Int): Long {
        if (durationMs <= 0) return 0
        return durationMs * sampleRate * BYTES_PER_SAMPLE / 1000L
    }

    /** Exact duration of [samples] at [sampleRate], in ms. */
    fun samplesToDurationMs(samples: Long, sampleRate: Int): Long =
        if (sampleRate <= 0) 0 else samples * 1000L / sampleRate

    /**
     * Char-weighted progress through the book.
     *
     * Weighting by characters (not chapter count) means one long chapter moves
     * the bar by more than one short one, so the percentage the user sees is the
     * percentage of speech actually rendered.
     */
    fun fraction(renderedChars: Long, totalChars: Long): Float {
        if (totalChars <= 0) return if (renderedChars > 0) 1f else 0f
        return (renderedChars.toFloat() / totalChars).coerceIn(0f, 1f)
    }

    /** Human-readable size, e.g. "340 MB". Pure, so it is unit-testable. */
    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "0 B"
        val value = bytes.toDouble()
        return when {
            bytes < 1_000 -> "$bytes B"
            bytes < 1_000_000 -> String.format("%.1f KB", value / 1_000)
            bytes < 1_000_000_000 -> String.format("%.1f MB", value / 1_000_000)
            else -> String.format("%.1f GB", value / 1_000_000_000)
        }
    }
}