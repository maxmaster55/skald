/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration

import com.skald.domain.tts.TtsVoice

/**
 * Assigns a distinct voice to each speaker so dialogue sounds like a cast rather
 * than one narrator reading everyone.
 *
 * This only has teeth on a multi-speaker engine: Piper offers 904 voices, Kokoro
 * 103, so a character can simply be given a different speaker id. On a
 * single-voice engine (Matcha, or the device voice) there is nothing to vary, so
 * everyone falls back to the one narrator and the feature is a no-op — which is
 * why the settings toggle is only meaningful for multi-speaker models.
 *
 * Assignment is deterministic and sticky within a session: the first time a
 * character speaks they are given the next unused voice, and they keep it. The
 * narrator always holds [narratorVoiceId] so prose stays anchored while the
 * dialogue voices rotate around it.
 */
class CharacterVoiceRegistry(
    private val narratorVoiceId: Int,
    availableVoices: List<TtsVoice>,
    /** Assignments restored from persistence: character name -> voice id. */
    initialAssignments: Map<String, Int> = emptyMap()
) {

    // Voices a character may be given: every voice except the narrator's, so
    // dialogue never collides with narration. Ordered for deterministic handout.
    private val dialoguePool: List<Int> =
        availableVoices.map { it.id }.filter { it != narratorVoiceId }

    private val assignments = LinkedHashMap<String, Int>().apply {
        // Keep only still-valid assignments in case the engine (and its voice
        // set) changed since these were saved.
        initialAssignments.forEach { (name, id) ->
            if (id == narratorVoiceId || id in dialoguePool) put(name, id)
        }
    }

    /** A stable reserve voice for dialogue we could not attribute to a name. */
    private val unknownVoiceId: Int = dialoguePool.firstOrNull() ?: narratorVoiceId

    /** The voice id to synthesize a given utterance with. */
    fun voiceFor(speaker: Speaker): Int = when (speaker) {
        is Speaker.Narrator -> narratorVoiceId
        is Speaker.UnknownSpeaker -> unknownVoiceId
        is Speaker.Character -> assignments.getOrPut(speaker.name) { nextVoice() }
    }

    /** Current name -> voice map, for persistence and for a manual-override UI. */
    fun assignments(): Map<String, Int> = LinkedHashMap(assignments)

    /** Override the voice chosen for a character, e.g. from the cast screen. */
    fun assign(name: String, voiceId: Int) {
        assignments[name] = voiceId
    }

    /**
     * Hand out the next pool voice not already in use, cycling once every voice
     * has been used. With hundreds of voices, collisions are effectively never
     * reached on a real book's cast.
     */
    private fun nextVoice(): Int {
        if (dialoguePool.isEmpty()) return narratorVoiceId
        val used = assignments.values.toSet()
        return dialoguePool.firstOrNull { it != unknownVoiceId && it !in used }
            ?: dialoguePool.filter { it != unknownVoiceId }.let { named ->
                // Reuse a voice once all are taken, but never the "unknown speaker"
                // one, or a named character would sound like anonymous dialogue.
                if (named.isEmpty()) narratorVoiceId else named[assignments.size % named.size]
            }
    }
}
