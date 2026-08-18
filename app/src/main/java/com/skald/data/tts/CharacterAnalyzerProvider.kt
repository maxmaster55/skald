/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import android.app.Application
import com.skald.domain.tts.narration.analysis.CharacterAnalyzer
import com.skald.domain.tts.narration.analysis.HeuristicCharacterAnalyzer
import com.skald.domain.tts.narration.analysis.LlmCharacterAnalyzer
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Chooses which [CharacterAnalyzer] to use and locates the deep-scan model.
 *
 * The heuristic is always available; the LLM is offered only once its model has
 * been downloaded. Keeping the choice here means the session just asks for "the
 * best available analyzer" and never touches MediaPipe or file paths.
 */
@Singleton
class CharacterAnalyzerProvider @Inject constructor(
    private val application: Application
) {

    /** Where the deep-scan model lives once downloaded. */
    val modelFile: File
        get() = File(File(application.filesDir, "models"), DEEP_SCAN_MODEL)

    val heuristic: CharacterAnalyzer = HeuristicCharacterAnalyzer()

    fun isDeepScanModelInstalled(): Boolean = modelFile.exists()

    /**
     * The model-backed analyzer, or null if its model is not installed. The
     * caller falls back to [heuristic] in that case.
     */
    fun deepScanAnalyzer(): CharacterAnalyzer? =
        if (isDeepScanModelInstalled()) LlmCharacterAnalyzer(application, modelFile) else null

    companion object {
        /** Gemma 3 270M, int4, in MediaPipe .task form. */
        const val DEEP_SCAN_MODEL = "gemma3-270m-it-int4.task"

        /** Public download for the deep-scan model. */
        const val DEEP_SCAN_MODEL_URL =
            "https://huggingface.co/litert-community/Gemma3-270m-IT/resolve/main/" +
                "gemma3-270m-it-int4.task"
    }
}
