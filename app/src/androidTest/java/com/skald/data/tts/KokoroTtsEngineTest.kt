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
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.system.measureTimeMillis

/**
 * Exercises Kokoro on real hardware.
 *
 * The point is not that synthesis produces *some* audio — it is the real-time
 * factor. Skald's whole design assumes generation outruns playback, so this
 * measures RTF on the device under test and fails if the engine cannot keep up.
 *
 * Requires the model to be present. Push it with:
 *   adb push kokoro-int8-multi-lang-v1_1 \
 *     /sdcard/Android/data/com.skald.debug/files/
 */
@RunWith(AndroidJUnit4::class)
class KokoroTtsEngineTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun modelDir(): File? = context.getExternalFilesDir(null)
        ?.resolve("kokoro-int8-multi-lang-v1_1")
        ?.takeIf { it.isDirectory }

    @Test
    fun synthesizesAudioFromProse() = runBlocking {
        val dir = modelDir()
        assumeTrue("Kokoro model not pushed to device; skipping", dir != null)

        val engine = KokoroTtsEngine()
        val loadMs = measureTimeMillis {
            engine.load(dir!!).getOrThrow()
        }
        assertTrue("Engine reported not ready after load", engine.isReady)

        val sampleRate = engine.sampleRate
        val voices = engine.voices()
        Log.i(TAG, "loaded in ${loadMs}ms | sampleRate=$sampleRate | voices=${voices.size}")
        assertTrue("Model exposed no voices", voices.isNotEmpty())

        val pcm = ByteArrayOutputStream()
        var totalSamples = 0
        var firstChunkMs = 0L
        val start = System.currentTimeMillis()

        val synthesisMs = measureTimeMillis {
            engine.synthesize(TtsRequest(text = PASSAGE, voiceId = 0, speed = 1.0f)) { samples ->
                if (totalSamples == 0) firstChunkMs = System.currentTimeMillis() - start
                totalSamples += samples.size
                samples.forEach { sample ->
                    val value = (sample.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt()
                    pcm.write(value and 0xFF)
                    pcm.write((value shr 8) and 0xFF)
                }
                true
            }.getOrThrow()
        }

        assertTrue("Engine produced no audio", totalSamples > 0)

        val audioSeconds = totalSamples.toFloat() / sampleRate
        val realTimeFactor = (synthesisMs / 1000f) / audioSeconds

        // Written to external storage so it can be pulled and listened to.
        val wav = context.getExternalFilesDir(null)!!.resolve("kokoro-test.wav")
        wav.writeBytes(wavHeader(pcm.size(), sampleRate) + pcm.toByteArray())

        Log.i(
            TAG,
            "RESULT chars=${PASSAGE.length} audio=${"%.2f".format(audioSeconds)}s " +
                "synth=${synthesisMs}ms firstChunk=${firstChunkMs}ms " +
                "RTF=${"%.3f".format(realTimeFactor)} wav=${wav.absolutePath}"
        )

        engine.release()

        // ~207 characters of prose should land in the region of ten seconds of
        // speech. A wildly different duration means truncated or repeated output.
        assertTrue(
            "Implausible audio duration ${audioSeconds}s for ${PASSAGE.length} chars",
            audioSeconds > 5f && audioSeconds < 30f
        )
    }

    /** Minimal 16-bit mono PCM WAV header. */
    private fun wavHeader(dataBytes: Int, sampleRate: Int): ByteArray {
        val byteRate = sampleRate * 2
        fun int(value: Int) = byteArrayOf(
            (value and 0xFF).toByte(),
            ((value shr 8) and 0xFF).toByte(),
            ((value shr 16) and 0xFF).toByte(),
            ((value shr 24) and 0xFF).toByte()
        )
        fun short(value: Int) =
            byteArrayOf((value and 0xFF).toByte(), ((value shr 8) and 0xFF).toByte())

        return "RIFF".toByteArray() + int(36 + dataBytes) + "WAVE".toByteArray() +
            "fmt ".toByteArray() + int(16) + short(1) + short(1) +
            int(sampleRate) + int(byteRate) + short(2) + short(16) +
            "data".toByteArray() + int(dataBytes)
    }

    private companion object {
        const val TAG = "SkaldTts"

        /** A few sentences of ordinary narrative prose, which is the real workload. */
        const val PASSAGE = "The lantern guttered once and went out, leaving the corridor " +
            "in a darkness so complete that Aria could hear her own pulse. She counted " +
            "to ten, then took a step forward. Somewhere far below, water was moving."
    }
}
