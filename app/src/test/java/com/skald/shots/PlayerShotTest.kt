/*
 * Skald — screenshot tests for every full-player state (states.md · Player),
 * in Peach Sorbet light and dark, to compare against the Doop state frames.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.shots

import android.app.Application
import android.provider.Settings
import com.skald.data.tts.playback.NarrationState
import com.skald.data.tts.playback.NarrationStatus
import com.skald.data.tts.playback.VoiceFallback
import com.skald.domain.tts.TtsEngineId
import com.skald.presentation.player.PlayerMachine
import com.skald.ui.player.PlayerContent
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = PHONE)
class PlayerShotTest {

    private val chapter412 = NarrationState(
        bookId = 1,
        bookTitle = "Lord of the Mysteries",
        author = "Cuttlefish That Loves Diving",
        chapterTitle = "The Fool's Gathering",
        chapterIndex = 411,
        chapterCount = 1430,
        text = "Nobody would say the newcomer's name aloud. They only looked at the empty seat, " +
            "then at him, then quickly away.",
        index = 120,
        total = 400,
        audibleIndex = 119,
        positionMs = 724_000L,
        durationMs = 724_000L + 1_711_000L,
        speed = 1.2f
    )

    @Before
    fun staticOrb() {
        // Reduced motion: the orb renders its static pose, so frames are stable.
        Settings.Global.putFloat(
            RuntimeEnvironment.getApplication().contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f
        )
    }

    private fun shootPhase(name: String, narration: NarrationState) {
        val phase = PlayerMachine.fromNarration(narration)
        shoot("Player-$name") {
            PlayerContent(
                phase = phase,
                cast = emptyList(),
                engineId = TtsEngineId.KOKORO,
                installedVoices = emptyList(),
                onEngineChange = {},
                onTogglePlayPause = {},
                onPreviousChapter = {},
                onNextChapter = {},
                onSkipBackward = {},
                onSkipForward = {},
                onSeekToChapter = {},
                onSeek = {},
                onSpeedChange = {},
                onSetSleepTimer = {},
                onAssignVoice = { _, _ -> },
                onStop = {},
                onBack = {}
            )
        }
    }

    @Test
    fun preparingVoice() = shootPhase(
        "PreparingVoice",
        chapter412.copy(status = NarrationStatus.PREPARING, audibleIndex = -1, text = "")
    )

    @Test
    fun playing() = shootPhase("Playing", chapter412.copy(status = NarrationStatus.PLAYING))

    @Test
    fun paused() = shootPhase("Paused", chapter412.copy(status = NarrationStatus.PAUSED))

    @Test
    fun bufferingNext() = shootPhase(
        "BufferingNext",
        chapter412.copy(
            status = NarrationStatus.PREPARING,
            chapterIndex = 412,
            chapterTitle = "The Tarot Club Convenes",
            positionMs = 0L,
            durationMs = 1_872_000L,
            text = ""
        )
    )

    @Test
    fun voiceError() = shootPhase(
        "VoiceError",
        chapter412.copy(
            status = NarrationStatus.PLAYING,
            fallback = VoiceFallback(
                failed = TtsEngineId.KOKORO,
                active = TtsEngineId.SYSTEM,
                detail = "OrtException: failed to allocate 48 MB for tensor"
            )
        )
    )

    @Test
    fun stopped() = shootPhase(
        "Error",
        chapter412.copy(
            status = NarrationStatus.ERROR,
            errorMessage = "Failed to start narration: AudioTrack init failed (-12)"
        )
    )
}
