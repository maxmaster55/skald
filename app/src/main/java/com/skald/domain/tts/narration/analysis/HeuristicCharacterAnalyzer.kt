/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration.analysis

import com.skald.domain.tts.narration.Gender
import com.skald.domain.tts.narration.GenderInferrer
import com.skald.domain.tts.narration.Speaker
import com.skald.domain.tts.narration.Utterance

/**
 * The always-on analyzer: names come straight from attribution, gender from
 * [GenderInferrer]. No model, instant, and the baseline the model pass improves
 * on. Gender is inferred from every line a character speaks, not just one, so
 * pronoun evidence accumulates across the book.
 */
class HeuristicCharacterAnalyzer(
    private val genderInferrer: GenderInferrer = GenderInferrer()
) : CharacterAnalyzer {

    override val requiresModel = false

    override suspend fun isReady() = true

    override suspend fun analyze(
        utterances: List<Utterance>,
        onProgress: suspend (Float) -> Unit
    ): List<CharacterProfile> {
        // Gather each character's lines plus the narration immediately around
        // them, which is where the revealing pronouns tend to live.
        val contextByName = LinkedHashMap<String, StringBuilder>()
        utterances.forEachIndexed { index, utterance ->
            val speaker = utterance.speaker
            if (speaker is Speaker.Character) {
                val builder = contextByName.getOrPut(speaker.name) { StringBuilder() }
                builder.append(' ').append(utterance.text)
                utterances.getOrNull(index - 1)?.let { builder.append(' ').append(it.text) }
                utterances.getOrNull(index + 1)?.let { builder.append(' ').append(it.text) }
            }
        }
        onProgress(1f)

        return contextByName.map { (name, context) ->
            CharacterProfile(
                name = name,
                gender = genderInferrer.infer(name, context.toString()),
                source = AnalysisSource.HEURISTIC
            )
        }
    }
}
