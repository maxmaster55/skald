/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

import com.skald.domain.tts.narration.Utterance

/**
 * One rendered chapter: the utterance list that becomes a single audio file.
 *
 * [index] is the 0-based chapter number used for file naming and resume state;
 * [title] is what the book's own [com.skald.domain.model.reader.ReaderText.Chapter]
 * marker called it, shown in the notification and playback metadata.
 */
data class ChapterPlan(
    val index: Int,
    val title: String,
    val utterances: List<Utterance>
) {
    /** Source characters to speak, the unit duration and size are estimated from. */
    val charCount: Long get() = utterances.sumOf { it.text.length.toLong() }
}