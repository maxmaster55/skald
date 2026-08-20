/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.skald.domain.tts.RemoteFile
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Matcha-TTS — the middle tier, and the best quality-per-millisecond of the three.
 *
 * Unlike the others it is split in two: an acoustic model that predicts a
 * mel-spectrogram, and a separate vocoder that turns that into audio. Skald
 * pairs it with HiFi-GAN v2, which at under 4 MB is the variant that makes
 * sense on a phone.
 */
@Singleton
class MatchaTtsEngine @Inject constructor() : SherpaTtsEngine() {

    override val model = MATCHA_LJSPEECH

    override fun buildModelConfig(modelDir: File, numThreads: Int) = OfflineTtsModelConfig(
        matcha = OfflineTtsMatchaModelConfig(
            acousticModel = resolveModelFile(
                modelDir,
                "model-steps-3.onnx",
                "model-steps-2.onnx"
            ).absolutePath,
            vocoder = requireFile(modelDir, VOCODER_FILE),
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

    private companion object {
        const val VOCODER_FILE = "hifigan_v2.onnx"

        val MATCHA_LJSPEECH = TtsModel(
            engineId = TtsEngineId.MATCHA,
            displayName = "Matcha LJSpeech",
            summary = "A single warm narrator. Nearly Kokoro's quality at a " +
                "fraction of the cost, but one voice only.",
            installDirName = "matcha-icefall-en_US-ljspeech",
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/" +
                "tts-models/matcha-icefall-en_US-ljspeech.tar.bz2",
            downloadBytes = 76_700_000L,
            installedBytes = 90_000_000L,
            license = "Apache-2.0",
            // Measured on a Kirin 990 (P40): 0.136, first audio in 1.0s —
            // comfortably the fastest of the three.
            realTimeFactor = 0.14f,
            extraFiles = listOf(
                RemoteFile(
                    url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/" +
                        "vocoder-models/hifigan_v2.onnx",
                    fileName = VOCODER_FILE,
                    sizeBytes = 3_700_000L
                )
            )
        )
    }
}
