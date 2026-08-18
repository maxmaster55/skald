/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration.analysis

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.skald.domain.tts.narration.Gender
import com.skald.domain.tts.narration.Utterance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The optional deep scan: a small on-device LLM (Gemma) reads the book and
 * reports the cast and each character's gender.
 *
 * This is the slower, more accurate pass the heuristic cannot manage — it reads
 * dialogue in context rather than pattern-matching one sentence, so it catches
 * speakers named far from their lines and infers gender from how a character is
 * described, not just their first name. It runs in the background while playback
 * proceeds on the heuristic's cast, then upgrades it.
 *
 * The model file is downloaded separately (a few hundred MB); [modelFile] points
 * at it. Inference is heavy, so the book is fed in chunks and results merged.
 */
class LlmCharacterAnalyzer(
    private val context: Context,
    private val modelFile: File,
    /** Sentences per prompt. Small enough to fit the model's context comfortably. */
    private val chunkSize: Int = 40
) : CharacterAnalyzer {

    override val requiresModel = true

    private var llm: LlmInference? = null

    override suspend fun isReady(): Boolean = modelFile.exists()

    private suspend fun ensureLoaded(): LlmInference = withContext(Dispatchers.IO) {
        llm ?: LlmInference.createFromOptions(
            context,
            LlmInference.LlmInferenceOptions.builder()
                .setModelPath(modelFile.absolutePath)
                .setMaxTokens(MAX_TOKENS)
                .build()
        ).also { llm = it }
    }

    override suspend fun analyze(
        utterances: List<Utterance>,
        onProgress: (Float) -> Unit
    ): List<CharacterProfile> = withContext(Dispatchers.Default) {
        val engine = ensureLoaded()
        val profiles = LinkedHashMap<String, Gender>()

        val chunks = utterances.chunked(chunkSize)
        chunks.forEachIndexed { index, chunk ->
            val prompt = buildPrompt(chunk.joinToString(" ") { it.text })
            val response = withContext(Dispatchers.IO) { engine.generateResponse(prompt) }
            parse(response).forEach { (name, gender) ->
                // Keep the first confident gender; don't let a later "unknown"
                // overwrite a known one.
                val existing = profiles[name]
                if (existing == null || existing == Gender.UNKNOWN) profiles[name] = gender
            }
            onProgress((index + 1f) / chunks.size)
        }

        profiles.map { (name, gender) ->
            CharacterProfile(name = name, gender = gender, source = AnalysisSource.MODEL)
        }
    }

    fun close() {
        llm?.close()
        llm = null
    }

    /**
     * Ask for a compact, parseable list. The model is small, so the instruction
     * is explicit and the format forgiving on the parse side.
     */
    private fun buildPrompt(passage: String): String = buildString {
        append("From the passage, list each speaking character and their gender ")
        append("(male, female, or unknown). One per line as: Name | gender. ")
        append("Only characters who speak. No commentary.\n\nPassage:\n")
        append(passage.take(MAX_PASSAGE_CHARS))
        append("\n\nCharacters:")
    }

    /** Parse `Name | gender` lines, tolerating extra prose the model may add. */
    private fun parse(response: String): List<Pair<String, Gender>> =
        response.lineSequence()
            .mapNotNull { line ->
                val parts = line.split('|', ':', '-').map { it.trim() }
                if (parts.size < 2) return@mapNotNull null
                val name = parts[0].removePrefix("*").trim().trim('.', ',').trim()
                if (name.isEmpty() || name.length > MAX_NAME_LEN || name.any { it.isDigit() }) {
                    return@mapNotNull null
                }
                name to genderOf(parts[1])
            }
            .toList()

    private fun genderOf(raw: String): Gender = when {
        raw.contains("female", ignoreCase = true) -> Gender.FEMALE
        raw.contains("male", ignoreCase = true) -> Gender.MALE
        else -> Gender.UNKNOWN
    }

    private companion object {
        const val MAX_TOKENS = 1024
        const val MAX_PASSAGE_CHARS = 3000
        const val MAX_NAME_LEN = 40
    }
}
