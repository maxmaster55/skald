/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Where a player stands with audio focus. */
enum class FocusState {
    /** No focus held. */
    IDLE,

    /** Focus held and audio playing. */
    PLAYING,

    /** Focus held, paused by the user (or by unplugged headphones): never auto-resume. */
    USER_PAUSED,

    /** Paused for a call or prompt: resume when focus comes back. */
    TRANSIENTLY_LOST
}

/** The system side of audio focus, so [PlaybackFocus] can be tested with a fake. */
interface AudioFocusPort {
    /** Ask for focus and watch for unplugged headphones. False when refused. */
    fun acquire(onFocusChange: (Int) -> Unit, onNoisy: () -> Unit): Boolean

    /** Give focus back and stop watching headphones. */
    fun release()
}

/**
 * Audio focus and headphone handling shared by narration and the audiobook
 * player. [pausePlayback] and [resumePlayback] must act on the player directly,
 * not call back into this class.
 */
class PlaybackFocus(
    private val port: AudioFocusPort,
    private val pausePlayback: () -> Unit,
    private val resumePlayback: () -> Unit
) {
    var state: FocusState = FocusState.IDLE
        private set

    /** Call before starting audio. False when focus was refused: do not play. */
    @Synchronized
    fun onPlay(): Boolean {
        if (state == FocusState.IDLE && !port.acquire(::onFocusChange, ::onNoisy)) return false
        state = FocusState.PLAYING
        return true
    }

    @Synchronized
    fun onPause() {
        if (state == FocusState.PLAYING || state == FocusState.TRANSIENTLY_LOST) state = FocusState.USER_PAUSED
    }

    /** Playback stopped, ended or failed. */
    @Synchronized
    fun onStop() {
        if (state == FocusState.IDLE) return
        port.release()
        state = FocusState.IDLE
    }

    @Synchronized
    fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                if (state == FocusState.PLAYING) pausePlayback()
                port.release()
                state = FocusState.IDLE
            }
            // Spoken word cannot be followed while ducked, so a duck request
            // pauses like any other short interruption.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> if (state == FocusState.PLAYING) {
                pausePlayback()
                state = FocusState.TRANSIENTLY_LOST
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (state == FocusState.TRANSIENTLY_LOST) {
                state = FocusState.PLAYING
                resumePlayback()
            }
        }
    }

    @Synchronized
    fun onNoisy() {
        if (state == FocusState.PLAYING) pausePlayback()
        if (state == FocusState.PLAYING || state == FocusState.TRANSIENTLY_LOST) state = FocusState.USER_PAUSED
    }
}

/** Builds [PlaybackFocus] instances bound to the real [AudioManager]. */
@Singleton
class PlaybackFocusFactory @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun create(pausePlayback: () -> Unit, resumePlayback: () -> Unit): PlaybackFocus =
        PlaybackFocus(SystemAudioFocusPort(context), pausePlayback, resumePlayback)
}

private class SystemAudioFocusPort(private val context: Context) : AudioFocusPort {

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var request: AudioFocusRequest? = null
    private var noisyReceiver: BroadcastReceiver? = null

    override fun acquire(onFocusChange: (Int) -> Unit, onNoisy: () -> Unit): Boolean {
        val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { onFocusChange(it) }
            .build()
        if (audioManager.requestAudioFocus(focusRequest) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        request = focusRequest
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) onNoisy()
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        noisyReceiver = receiver
        return true
    }

    override fun release() {
        request?.let(audioManager::abandonAudioFocusRequest)
        request = null
        noisyReceiver?.let(context::unregisterReceiver)
        noisyReceiver = null
    }
}
