package com.skald.data.audio

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackFocusTest {

    private class FakePort(var grant: Boolean = true) : AudioFocusPort {
        var held = false
        override fun acquire(onFocusChange: (Int) -> Unit, onNoisy: () -> Unit): Boolean {
            held = grant
            return grant
        }
        override fun release() {
            held = false
        }
    }

    private val port = FakePort()
    private var pauses = 0
    private var resumes = 0
    private val focus = PlaybackFocus(port, pausePlayback = { pauses++ }, resumePlayback = { resumes++ })

    @Test
    fun playAcquiresFocus() {
        assertTrue(focus.onPlay())
        assertTrue(port.held)
        assertEquals(FocusState.PLAYING, focus.state)
    }

    @Test
    fun refusedFocusMeansDoNotPlay() {
        port.grant = false
        assertFalse(focus.onPlay())
        assertEquals(FocusState.IDLE, focus.state)
    }

    @Test
    fun transientLossPausesAndGainResumes() {
        focus.onPlay()
        focus.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertEquals(1, pauses)
        assertEquals(FocusState.TRANSIENTLY_LOST, focus.state)
        focus.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(1, resumes)
        assertEquals(FocusState.PLAYING, focus.state)
    }

    @Test
    fun duckRequestPausesLikeTransientLoss() {
        focus.onPlay()
        focus.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(1, pauses)
        assertEquals(FocusState.TRANSIENTLY_LOST, focus.state)
    }

    @Test
    fun gainDoesNotResumeWhenUserPausedDuringTheLoss() {
        focus.onPlay()
        focus.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        focus.onPause()
        focus.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(0, resumes)
        assertEquals(FocusState.USER_PAUSED, focus.state)
    }

    @Test
    fun gainDoesNotResumeWhenUserHadPausedBeforeTheLoss() {
        focus.onPlay()
        focus.onPause()
        focus.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        focus.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(0, pauses)
        assertEquals(0, resumes)
    }

    @Test
    fun permanentLossPausesAndReleasesFocus() {
        focus.onPlay()
        focus.onFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(1, pauses)
        assertFalse(port.held)
        assertEquals(FocusState.IDLE, focus.state)
        focus.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(0, resumes)
    }

    @Test
    fun noisyPausesAndNeverAutoResumes() {
        focus.onPlay()
        focus.onNoisy()
        assertEquals(1, pauses)
        assertEquals(FocusState.USER_PAUSED, focus.state)
        focus.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(0, resumes)
    }

    @Test
    fun noisyDuringTransientLossCancelsTheResume() {
        focus.onPlay()
        focus.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        focus.onNoisy()
        focus.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(1, pauses)
        assertEquals(0, resumes)
    }

    @Test
    fun stopReleasesAndPlayReacquires() {
        focus.onPlay()
        focus.onStop()
        assertFalse(port.held)
        assertEquals(FocusState.IDLE, focus.state)
        assertTrue(focus.onPlay())
        assertTrue(port.held)
    }
}
