/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.playback

import com.skald.domain.tts.TtsVoice
import com.skald.domain.tts.narration.Gender

/**
 * Hands out voices matched to a character's gender.
 *
 * Only works to the extent the engine labels its voices: Kokoro's ids encode
 * gender, most others do not. When the matching pool is empty — the common case
 * today, since a plain voice list carries no gender — it falls back to any
 * unused voice, so casting degrades gracefully to "distinct voice per character"
 * rather than failing. As voice manifests gain gender labels this starts
 * matching for free.
 */
class VoiceGenderPools(
    voices: List<TtsVoice>,
    private val narratorVoiceId: Int
) {

    private val byGender: Map<Gender, List<Int>> = voices
        .map { it.id }
        .filter { it != narratorVoiceId }
        .groupBy { id -> voices.first { it.id == id }.gender }

    private val anyPool: List<Int> = voices.map { it.id }.filter { it != narratorVoiceId }
    private val used = mutableSetOf<Int>()

    /** Next unused voice matching [gender], else any unused voice, else narrator. */
    fun nextVoice(gender: Gender): Int {
        val preferred = byGender[gender].orEmpty().firstOrNull { it !in used }
        val chosen = preferred
            ?: anyPool.firstOrNull { it !in used }
            ?: anyPool.getOrNull(used.size % anyPool.size.coerceAtLeast(1))
            ?: narratorVoiceId
        used += chosen
        return chosen
    }
}
