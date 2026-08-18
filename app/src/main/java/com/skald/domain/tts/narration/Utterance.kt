/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration

/**
 * The smallest unit Skald speaks: one sentence, tagged with who is saying it.
 *
 * The player synthesizes these one at a time. [speaker] drives the character
 * voices feature — narration and each detected character map to a different
 * voice — and also feeds sentence-level highlighting in the reader, since every
 * utterance carries its exact span back into the source text.
 */
data class Utterance(
    val text: String,
    val speaker: Speaker,
    /** Index of the [com.skald.domain.model.reader.ReaderText] block this came from. */
    val blockIndex: Int,
    /** Character offset of this sentence within that block. */
    val startInBlock: Int,
    val endInBlock: Int
)

/** Who is speaking a given sentence. */
sealed interface Speaker {
    /** Prose outside of quotation marks. */
    data object Narrator : Speaker

    /**
     * A named character speaking dialogue. [name] is normalised (trimmed, title
     * case) so "Elara", "elara" and "ELARA" resolve to one voice.
     */
    data class Character(val name: String) : Speaker

    /** Dialogue whose speaker could not be attributed. Voiced distinctly from narration. */
    data object UnknownSpeaker : Speaker
}
