/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat

/**
 * Audio focus and "headphones unplugged" handling shared by the narration and
 * generated-audiobook services.
 *
 * Without it a phone call, a navigation prompt or another media app plays on
 * top of the book, and pulling the headphones blasts the book out of the
 * speaker. Speech is a poor candidate for ducking — a quieter narrator under a
 * notification ping is still unintelligible — so every loss, including
 * "can duck", pauses; only a loss we caused by pausing is resumed on regaining
 * focus, never a pause the user chose.
 *
 * @param onPause Pauses playback and returns true only if it was actually
 * playing, so a user-paused book is not restarted when focus comes back.
 * @param onResume Resumes playback after a transient loss.
 */
class PlaybackAudioFocus(
    private val context: Context,
    private val onPause: () -> Boolean,
    private val onResume: () -> Unit
) {

    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var held = false
    private var resumeOnGain = false
    private var noisyRegistered = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnGain) {
                resumeOnGain = false
                onResume()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                // Permanent: another app took over, so do not fight it for focus.
                held = false
                resumeOnGain = false
                onPause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> resumeOnGain = onPause()
        }
    }

    private val request = AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributesCompat.Builder()
                .setUsage(AudioAttributesCompat.USAGE_MEDIA)
                .setContentType(AudioAttributesCompat.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setOnAudioFocusChangeListener(focusListener)
        .build()

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                resumeOnGain = false
                onPause()
            }
        }
    }

    /** Call when playback is starting or running; cheap to repeat. */
    fun acquire() {
        if (!held) {
            held = AudioManagerCompat.requestAudioFocus(audioManager, request) ==
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        if (!noisyRegistered) {
            ContextCompat.registerReceiver(
                context,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyRegistered = true
        }
    }

    /** Call when the service stops; gives focus back so other audio can resume. */
    fun release() {
        resumeOnGain = false
        if (held) {
            AudioManagerCompat.abandonAudioFocusRequest(audioManager, request)
            held = false
        }
        if (noisyRegistered) {
            runCatching { context.unregisterReceiver(noisyReceiver) }
            noisyRegistered = false
        }
    }
}
