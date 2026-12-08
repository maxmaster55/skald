/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Kitten Nano — the smallest tier, for low-memory devices.
 *
 * At 45 MB installed it is the lightest neural option Skald ships. Upstream
 * warns it has no internal streaming, but that costs nothing here: Skald feeds
 * every engine a sentence at a time regardless, so audio still arrives per
 * sentence. The trade is plainness — a flatter delivery than Piper — in
 * exchange for the smallest footprint and RAM cost.
 */
@Singleton
class KittenTtsEngine @Inject constructor() : SherpaTtsEngine() {

    override val model = KITTEN_NANO_V0_8

    override fun buildModelConfig(modelDir: File, numThreads: Int) = OfflineTtsModelConfig(
        kitten = OfflineTtsKittenModelConfig(
            model = resolveModelFile(modelDir, "model.int8.onnx", "model.onnx").absolutePath,
            voices = requireFile(modelDir, "voices.bin"),
            tokens = requireFile(modelDir, "tokens.txt"),
            dataDir = requireFile(modelDir, "espeak-ng-data")
        ),
        numThreads = numThreads,
        // Off deliberately: sherpa-onnx logs every tensor shape per utterance at
        // this level, which on a book-length narration is thousands of lines a
        // minute competing with the timing logs that answer real questions.
        debug = false,
        provider = provider
    )

    private companion object {
        val KITTEN_NANO_V0_8 = TtsModel(
            engineId = TtsEngineId.KITTEN,
            displayName = "Kitten Nano",
            summary = "The smallest download and lightest on memory. Plainer " +
                "than Piper, but fast and easy on low-end devices.",
            installDirName = "kitten-nano-en-v0_8-int8",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/" +
                "tts-models/kitten-nano-en-v0_8-int8.tar.bz2",
            downloadBytes = 31_200_000L,
            installedBytes = 45_000_000L,
            license = "Apache-2.0",
            // Measured on a Kirin 990 (P40): 0.43, and the quickest to load
            // (0.9s) — the lightweight tier lives up to its name.
            realTimeFactor = 0.43f
        )
    }
}
