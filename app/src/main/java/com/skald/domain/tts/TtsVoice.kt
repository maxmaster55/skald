/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts

/**
 * A single speaker offered by an engine.
 *
 * [id] is the engine's own speaker index and is only meaningful to the engine
 * that produced it, so it must always be paired with a [TtsEngineId] when stored.
 */
data class TtsVoice(
    val id: Int,
    val displayName: String,
    /** BCP-47-ish tag, e.g. `en-US`. Used to pick a sensible default per book. */
    val language: String,
    /**
     * The voice's own gender where the engine labels it (Kokoro ids encode it),
     * else [com.skald.domain.tts.narration.Gender.UNKNOWN]. Drives gender-matched
     * character casting.
     */
    val gender: com.skald.domain.tts.narration.Gender =
        com.skald.domain.tts.narration.Gender.UNKNOWN
)

/** One unit of work handed to an engine — in practice a sentence or two. */
data class TtsRequest(
    val text: String,
    val voiceId: Int,
    /** 1.0 is the model's natural pace; the reader exposes 0.5x–3.0x. */
    val speed: Float = 1.0f,
    /**
     * 1.0 is the voice's natural pitch. Only honoured by engines that can
     * actually shift pitch (currently the system engine) — see
     * [com.skald.data.tts.TtsPreferences.pitch].
     */
    val pitch: Float = 1.0f
)
