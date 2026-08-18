/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.llm

import android.app.Application
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import com.skald.core.log.logE
import com.skald.data.tts.CharacterAnalyzerProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * General-purpose access to the language model the app already ships with.
 *
 * This is the same Qwen2.5-0.5B `.task` file the deep character scan downloads —
 * the app deliberately does not gain a second model for question answering. Half
 * a gigabyte is a lot to ask a reader to download once; asking twice for two
 * models that do the same kind of work would be indefensible on a phone.
 *
 * Calls are serialised behind a mutex because MediaPipe holds one native context
 * per engine, and two concurrent generations on it crash rather than queue. The
 * engine is loaded on first use and can be [release]d to give the memory back.
 */
@Singleton
class OnDeviceLlm @Inject constructor(
    private val application: Application,
    private val analyzers: CharacterAnalyzerProvider
) {

    private val mutex = Mutex()

    @Volatile
    private var engine: LlmInference? = null

    /** False until the user has downloaded the model in Voice settings. */
    fun isAvailable(): Boolean = analyzers.isDeepScanModelInstalled()

    /**
     * Run [prompt] to completion.
     *
     * Greedy by default (temperature 0): a question about the text of a novel has
     * a right answer, and sampling only invents variation where none is wanted.
     */
    suspend fun generate(prompt: String, temperature: Float = 0f): Result<String> =
        mutex.withLock {
            runCatching {
                val llm = ensureLoaded()
                withContext(Dispatchers.IO) {
                    LlmInferenceSession.createFromOptions(
                        llm,
                        LlmInferenceSession.LlmInferenceSessionOptions.builder()
                            .setTemperature(temperature)
                            .setTopK(TOP_K)
                            .build()
                    ).use { session ->
                        session.addQueryChunk(prompt)
                        session.generateResponse()
                    }
                }
            }.onFailure { logE(TAG, "Generation failed: ${it.message}") }
        }

    private suspend fun ensureLoaded(): LlmInference = withContext(Dispatchers.IO) {
        engine ?: LlmInference.createFromOptions(
            application,
            LlmInference.LlmInferenceOptions.builder()
                .setModelPath(analyzers.modelFile.absolutePath)
                .setMaxTokens(MAX_TOKENS)
                .setMaxTopK(TOP_K)
                .build()
        ).also { engine = it }
    }

    /** Hands the model's native memory back. The next call reloads it. */
    fun release() {
        runCatching { engine?.close() }
        engine = null
    }

    /**
     * Wraps an instruction in Qwen's ChatML template.
     *
     * Not optional: fed raw text this model continues the passage instead of
     * following the instruction, which is the difference between an answer and
     * the novel being auto-completed at the user.
     */
    fun chatPrompt(system: String, user: String): String =
        "<|im_start|>system\n$system<|im_end|>\n" +
            "<|im_start|>user\n$user<|im_end|>\n" +
            "<|im_start|>assistant\n"

    private companion object {
        const val TAG = "OnDeviceLlm"

        /** Enough for a retrieved context of a few passages plus an answer. */
        const val MAX_TOKENS = 2048
        const val TOP_K = 1
    }
}
