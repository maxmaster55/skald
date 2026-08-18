/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts.narration.analysis

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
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
                .setMaxTopK(TOP_K)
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
            // A fresh greedy session per chunk: extraction wants the same cast
            // every run, so temperature 0 / topK 1 rather than the chat default.
            val response = withContext(Dispatchers.IO) {
                LlmInferenceSession.createFromOptions(
                    engine,
                    LlmInferenceSession.LlmInferenceSessionOptions.builder()
                        .setTemperature(0.0f)
                        .setTopK(TOP_K)
                        .build()
                ).use { session ->
                    session.addQueryChunk(prompt)
                    session.generateResponse()
                }
            }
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
     * Qwen2.5-Instruct only follows instructions when the prompt is wrapped in
     * its ChatML template; fed raw text it just continues it, which is why an
     * un-templated prompt made the model echo the format header. A one-shot
     * example pins the output format for a model this small.
     */
    private fun buildPrompt(passage: String): String {
        val instruction = buildString {
            append("List each character who SPEAKS in the passage and their gender ")
            append("(male, female, or unknown). Output only lines of `Name | gender`, ")
            append("nothing else.\n\n")
            append("Example passage:\n")
            append("\"I won't,\" said Tom. Mary laughed. \"You always say that,\" she replied.\n")
            append("Example output:\n")
            append("Tom | male\n")
            append("Mary | female\n\n")
            append("Passage:\n")
            append(passage.take(MAX_PASSAGE_CHARS))
        }
        return "<|im_start|>system\nYou extract character names and genders from prose." +
            "<|im_end|>\n<|im_start|>user\n$instruction<|im_end|>\n<|im_start|>assistant\n"
    }

    /**
     * Find every `Name | gender` pair anywhere in the response with one regex,
     * rather than trusting the model to put each on its own clean line. Names are
     * one or two capitalised words; the format's own words are rejected.
     */
    private fun parse(response: String): List<Pair<String, Gender>> =
        PAIR.findAll(response)
            .mapNotNull { match ->
                val name = match.groupValues[1].trim().trim('.', ',', '*').trim()
                if (name.isEmpty() || name.lowercase() in NON_CHARACTER_WORDS) return@mapNotNull null
                name to genderOf(match.groupValues[2])
            }
            .distinctBy { it.first }
            .toList()

    private fun genderOf(raw: String): Gender = when {
        raw.contains("female", ignoreCase = true) -> Gender.FEMALE
        raw.contains("male", ignoreCase = true) -> Gender.MALE
        else -> Gender.UNKNOWN
    }

    private companion object {
        val NON_CHARACTER_WORDS = setOf(
            "name", "character", "characters", "gender", "male", "female",
            "unknown", "narrator", "output", "example", "passage", "none"
        )

        const val MAX_TOKENS = 1024
        const val TOP_K = 1

        /** `Name` (1-2 capitalised words) then a separator then a gender word. */
        val PAIR = Regex(
            "([A-Z][A-Za-z'\\-]+(?: [A-Z][A-Za-z'\\-]+)?)\\s*[|:\\-]\\s*" +
                "(?i:(male|female|unknown))"
        )
        const val MAX_PASSAGE_CHARS = 3000
        const val MAX_NAME_LEN = 40
    }
}
