/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.skald.domain.tts.TtsRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.system.measureTimeMillis

/**
 * Measures every engine on real hardware.
 *
 * Diagnostic rather than pass/fail: real-time factor is a property of the
 * device, and the point is to choose the default engine from measurements
 * instead of vendor claims. The Kokoro numbers this produced are why Piper,
 * not Kokoro, is the shipped default.
 *
 * Push the models first:
 *   adb push <model-dir> /sdcard/Android/data/com.skald.debug/files/
 */
@RunWith(AndroidJUnit4::class)
class TtsEngineBenchmarkTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun compareEngines() = runBlocking {
        val root = context.getExternalFilesDir(null)
        assumeTrue("No external files dir", root != null)

        Log.i(TAG, "cores=${Runtime.getRuntime().availableProcessors()}")

        val candidates = listOf<Pair<String, () -> SherpaTtsEngine>>(
            "kokoro-int8-multi-lang-v1_1" to { KokoroTtsEngine() },
            "vits-piper-en_US-libritts_r-medium" to { PiperTtsEngine() },
            "matcha-icefall-en_US-ljspeech" to { MatchaTtsEngine() },
            "kitten-nano-en-v0_8-int8" to { KittenTtsEngine() }
        )

        for ((dirName, factory) in candidates) {
            val dir = root!!.resolve(dirName)
            if (!dir.isDirectory) {
                Log.i(TAG, "SKIP $dirName (not pushed)")
                continue
            }
            measure(dirName, dir, factory())
        }
    }

    /**
     * CPU against NNAPI, on the same engine and the same passage.
     *
     * The only way to answer whether the NPU helps. Live narration cannot answer
     * it — that loop is paced by the speaker, so every provider looks identical
     * — and "it feels slow" is not a measurement. What matters is the real-time
     * factor of synthesis itself, which is what decides whether generating a
     * whole audiobook takes twenty minutes or two hours.
     */
    @Test
    fun compareProviders(): Unit = runBlocking {
        val root = context.getExternalFilesDir(null)
        assumeTrue("No external files dir", root != null)

        val report = StringBuilder()
        report.append("root=").append(root?.absolutePath).append('\n')
        report.append("contains=")
            .append(root?.list()?.joinToString(",") ?: "null").append('\n')

        val candidates = listOf<Pair<String, () -> SherpaTtsEngine>>(
            "vits-piper-en_US-libritts_r-medium" to { PiperTtsEngine() },
            "matcha-icefall-en_US-ljspeech" to { MatchaTtsEngine() },
            "kitten-nano-en-v0_8-int8" to { KittenTtsEngine() }
        )

        for ((dirName, factory) in candidates) {
            val dir = root!!.resolve(dirName)
            if (!dir.isDirectory) continue

            for (provider in listOf(SherpaTtsEngine.PROVIDER_CPU, SherpaTtsEngine.PROVIDER_NNAPI)) {
                val engine = factory()
                // Set before load: the execution provider is fixed when the ONNX
                // session is created and cannot be changed afterwards.
                engine.provider = provider
                val loaded = runCatching { engine.load(dir).getOrThrow() }
                if (loaded.isFailure) {
                    Log.e(TAG, "$dirName [$provider] load failed: " +
                        "${loaded.exceptionOrNull()?.message}")
                    continue
                }

                run(engine, WARMUP)
                val best = minOf(run(engine, PASSAGE).rtf, run(engine, PASSAGE).rtf)
                val line = "$dirName [$provider] RTF=${"%.3f".format(best)}"
                Log.i(TAG, "PROVIDER $line")
                // Logcat on this device rotates fast enough to lose a two-minute
                // run's output, so the numbers go to a file as well.
                report.append(line).append('\n')
                engine.release()
            }
        }

        // Reported through the assertion message: this device's logcat rotates
        // fast enough to lose a two-minute run, and the XML report always keeps
        // a failure string. The numbers are the deliverable, not a pass/fail.
        throw AssertionError("TTS PROVIDER BENCHMARK\n$report")
    }

    private suspend fun measure(name: String, dir: File, engine: SherpaTtsEngine) {
        val loadResult = runCatching {
            val loadMs = measureTimeMillis { engine.load(dir).getOrThrow() }
            loadMs
        }
        if (loadResult.isFailure) {
            Log.e(TAG, "$name FAILED to load: ${loadResult.exceptionOrNull()?.message}")
            return
        }

        // ONNX Runtime defers setup to the first inference, so the first call is
        // not representative of steady-state playback.
        run(engine, WARMUP)
        val first = run(engine, PASSAGE)
        val second = run(engine, PASSAGE)
        val rtf = minOf(first.rtf, second.rtf)

        Log.i(
            TAG,
            "$name load=${loadResult.getOrNull()}ms voices=${engine.voices().size} " +
                "rate=${engine.sampleRate} RTF=${"%.3f".format(rtf)} " +
                "firstChunk=${second.firstChunkMs}ms audio=${"%.2f".format(second.audioSeconds)}s " +
                (if (rtf < 0.8f) "-> keeps up with playback" else "-> TOO SLOW for live playback")
        )
        engine.release()
    }

    private data class Run(val rtf: Float, val firstChunkMs: Long, val audioSeconds: Float)

    private suspend fun run(engine: SherpaTtsEngine, text: String): Run {
        var samples = 0
        var firstChunkMs = 0L
        val start = System.currentTimeMillis()
        val elapsed = measureTimeMillis {
            engine.synthesize(TtsRequest(text = text, voiceId = 0)) { chunk ->
                if (samples == 0) firstChunkMs = System.currentTimeMillis() - start
                samples += chunk.size
                true
            }.getOrThrow()
        }
        val audioSeconds = samples.toFloat() / engine.sampleRate
        return Run((elapsed / 1000f) / audioSeconds, firstChunkMs, audioSeconds)
    }

    private companion object {
        const val TAG = "SkaldBench"
        const val WARMUP = "A short warm up sentence."
        const val PASSAGE = "The lantern guttered once and went out, leaving the corridor " +
            "in a darkness so complete that Aria could hear her own pulse. She counted " +
            "to ten, then took a step forward. Somewhere far below, water was moving."
    }
}
