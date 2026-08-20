/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.playback

import android.app.Application
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.skald.domain.tts.narration.NarrationBlock
import com.skald.domain.tts.narration.NarrationSegmenter
import com.skald.domain.tts.narration.analysis.LlamaCharacterAnalyzer
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.system.measureTimeMillis

/**
 * Verifies the on-device LLM deep scan actually runs, using the Qwen model that
 * must already be downloaded into files/models. Skips if the model is absent.
 */
@RunWith(AndroidJUnit4::class)
class DeepScanTest {

    private val app = InstrumentationRegistry.getInstrumentation()
        .targetContext.applicationContext as Application

    @Test
    fun runsDeepScanOnDevice() = runBlocking {
        val model = File(File(app.filesDir, "models"), "Qwen2.5-0.5B-Instruct_q8_ekv1280.task")
        assumeTrue("Deep-scan model not downloaded; skipping", model.exists())
        Log.i(TAG, "model=${model.length() / 1_000_000}MB")

        val passage = listOf(
            "The lantern guttered and went out.",
            "\"We should go now,\" said Elara.",
            "Marcus shook his head. \"Not yet,\" he whispered.",
            "\"Why are you afraid?\" she asked him.",
            "Marcus said nothing for a long while."
        )
        val utterances = NarrationSegmenter().segment(
            passage.mapIndexed { i, t -> NarrationBlock(i, t) }
        )

        val analyzer = LlamaCharacterAnalyzer(app, model)
        lateinit var profiles: List<com.skald.domain.tts.narration.analysis.CharacterProfile>
        val ms = measureTimeMillis {
            profiles = analyzer.analyze(utterances) { f -> Log.i(TAG, "progress=$f") }
        }
        analyzer.close()

        Log.i(TAG, "deep scan took ${ms}ms, profiles=$profiles")
        // The value here is qualitative: log what the model produced so we can
        // judge whether 0.5B is accurate enough. It must at least run and parse.
        profiles.forEach { Log.i(TAG, "CHARACTER ${it.name} -> ${it.gender}") }
    }

    private companion object {
        const val TAG = "SkaldDeepScan"
    }
}
