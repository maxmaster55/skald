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
import com.skald.data.tts.AndroidSystemTtsEngine
import com.skald.domain.tts.narration.CharacterVoiceRegistry
import com.skald.domain.tts.narration.GenderInferrer
import com.skald.domain.tts.narration.NarrationBlock
import com.skald.domain.tts.narration.NarrationSegmenter
import com.skald.domain.tts.narration.Speaker
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end playback on the device, using the built-in system TTS so it needs
 * no downloaded model. Exercises the whole chain: segmentation and attribution,
 * the system engine's synthesize-to-PCM bridge, the [NarrationPlayer]'s
 * AudioTrack loop, and state advancing sentence by sentence. Real audio plays.
 */
@RunWith(AndroidJUnit4::class)
class NarrationPlaybackTest {

    private val app = InstrumentationRegistry.getInstrumentation()
        .targetContext.applicationContext as Application

    private val passage = listOf(
        "The lantern guttered and went out.",
        "\"We should go now,\" said Elara.",
        "Marcus shook his head. \"Not yet,\" he whispered.",
        "She counted to ten and stepped into the dark."
    )

    @Test
    fun segmentsAttributesAndPlays() = runBlocking {
        val blocks = passage.mapIndexed { i, t -> NarrationBlock(i, t) }
        val utterances = NarrationSegmenter().segment(blocks)
        assertTrue("Expected several sentences", utterances.size >= 4)

        val characters = utterances.mapNotNull { (it.speaker as? Speaker.Character)?.name }.toSet()
        Log.i(TAG, "characters=$characters")
        assertTrue("Elara not attributed", "Elara" in characters)
        assertTrue("Marcus not attributed", "Marcus" in characters)

        val gender = GenderInferrer()
        assertEquals(
            com.skald.domain.tts.narration.Gender.FEMALE,
            gender.infer("Elara", "she said")
        )
        assertEquals(
            com.skald.domain.tts.narration.Gender.MALE,
            gender.infer("Marcus", "he whispered")
        )

        val engine = AndroidSystemTtsEngine(app)
        val loaded = engine.load(app.cacheDir)
        if (loaded.isFailure) {
            Log.w(TAG, "No system TTS on this device; skipping playback leg")
            return@runBlocking
        }
        Log.i(TAG, "system TTS voices=${engine.voices().size} rate=${engine.sampleRate}")

        val registry = CharacterVoiceRegistry(
            narratorVoiceId = 0,
            availableVoices = engine.voices()
        )

        val player = NarrationPlayer(
            engine = engine,
            voiceSelector = { registry.voiceFor(it.speaker) },
            speed = { 1.0f }
        )
        player.setPlaylist(utterances)
        player.play()

        val reached = withTimeoutOrNull(30_000) {
            while (true) {
                val state = player.state.value
                if (state.status == NarrationStatus.PLAYING && state.index >= 1) return@withTimeoutOrNull true
                if (state.status == NarrationStatus.ENDED) return@withTimeoutOrNull true
                delay(100)
            }
            @Suppress("UNREACHABLE_CODE") false
        }
        Log.i(TAG, "final state=${player.state.value}")
        assertNotNull("Playback never advanced", reached)
        assertTrue(
            "Playback did not advance",
            player.state.value.index >= 1 || player.state.value.status == NarrationStatus.ENDED
        )

        player.release()
        engine.release()
    }

    private companion object {
        const val TAG = "SkaldPlayback"
    }
}
