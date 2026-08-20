/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Piper (VITS) — the tier that actually makes listen-while-converting work.
 *
 * An order of magnitude faster than Kokoro and a fraction of the download, at
 * the cost of a flatter delivery over long prose. The LibriTTS-R build is
 * trained on audiobook narration and ships many speakers, which is what makes
 * it a reasonable default for a reading app rather than just the fast option.
 */
@Singleton
class PiperTtsEngine @Inject constructor() : SherpaTtsEngine() {

    override val model = PIPER_LIBRITTS_R_MEDIUM

    override fun buildModelConfig(modelDir: File, numThreads: Int) = OfflineTtsModelConfig(
        vits = OfflineTtsVitsModelConfig(
            model = resolveModelFile(
                modelDir,
                "en_US-libritts_r-medium.int8.onnx",
                "en_US-libritts_r-medium.onnx"
            ).absolutePath,
            lexicon = joinExisting(modelDir, listOf("lexicon.txt")),
            tokens = requireFile(modelDir, "tokens.txt"),
            dataDir = optionalDir(modelDir, "espeak-ng-data")
        ),
        numThreads = numThreads,
        // Off deliberately: sherpa-onnx logs every tensor shape per utterance at
        // this level, which on a book-length narration is thousands of lines a
        // minute competing with the timing logs that answer real questions.
        debug = false,
        provider = provider
    )

    /** Piper ships numbered LibriTTS speakers with no names of their own. */
    override fun defaultVoiceName(index: Int) = "Narrator ${index + 1}"

    private companion object {
        val PIPER_LIBRITTS_R_MEDIUM = TtsModel(
            engineId = TtsEngineId.PIPER,
            displayName = "Piper LibriTTS-R",
            summary = "Fast enough to listen while a book converts, with 904 " +
                "narrators to choose from. The recommended default.",
            installDirName = "vits-piper-en_US-libritts_r-medium",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/" +
                "tts-models/vits-piper-en_US-libritts_r-medium-int8.tar.bz2",
            downloadBytes = 23_400_000L,
            installedBytes = 90_000_000L,
            license = "MIT (model: CC-BY-4.0)",
            // Measured on a Kirin 990 (P40): 0.303, first audio in 1.7s.
            realTimeFactor = 0.30f
        )
    }
}
