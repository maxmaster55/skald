/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Kokoro-82M — the best-sounding model that fits on a phone, and the slowest.
 *
 * Measured at RTF 1.60-1.90 on a Kirin 990 (the upper end once the device has
 * warmed up), meaning generation runs well behind playback, so this tier cannot
 * feed live listening on hardware of that class.
 * It earns its place as the convert-ahead option: queue a book, let it render
 * in the background, listen later at full quality.
 */
@Singleton
class KokoroTtsEngine @Inject constructor() : SherpaTtsEngine() {

    override val model = KOKORO_MULTI_LANG_V1_1

    override fun buildModelConfig(modelDir: File, numThreads: Int) = OfflineTtsModelConfig(
        kokoro = OfflineTtsKokoroModelConfig(
            model = resolveModelFile(modelDir, "model.int8.onnx", "model.onnx").absolutePath,
            voices = requireFile(modelDir, "voices.bin"),
            tokens = requireFile(modelDir, "tokens.txt"),
            dataDir = requireFile(modelDir, "espeak-ng-data"),
            // Lexicons override espeak's guesses for words it mispronounces.
            lexicon = joinExisting(modelDir, LEXICONS),
            // Chinese word segmentation; skipped when absent so English-only
            // builds do not pay to load it.
            dictDir = optionalDir(modelDir, "dict")
        ),
        numThreads = numThreads,
        // Off deliberately: sherpa-onnx logs every tensor shape per utterance at
        // this level, which on a book-length narration is thousands of lines a
        // minute competing with the timing logs that answer real questions.
        debug = false,
        provider = provider
    )

    override fun ruleFsts(modelDir: File) = joinExisting(modelDir, RULE_FSTS)

    private companion object {
        val LEXICONS = listOf("lexicon-us-en.txt", "lexicon-gb-en.txt", "lexicon-zh.txt")
        val RULE_FSTS = listOf("number-zh.fst", "date-zh.fst", "phone-zh.fst")

        val KOKORO_MULTI_LANG_V1_1 = TtsModel(
            engineId = TtsEngineId.KOKORO,
            displayName = "Kokoro 82M",
            summary = "Best quality, 103 voices. Too slow for live playback on " +
                "most phones — best used to convert a book ahead of time.",
            installDirName = "kokoro-int8-multi-lang-v1_1",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/" +
                "tts-models/kokoro-int8-multi-lang-v1_1.tar.bz2",
            downloadBytes = 147_000_000L,
            installedBytes = 207_000_000L,
            license = "Apache-2.0",
            realTimeFactor = 1.60f
        )
    }
}
