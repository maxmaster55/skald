/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.media.session.MediaButtonReceiver
import com.skald.R
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps narration playing when the app is backgrounded and puts standard
 * controls in the notification shade and on the lock screen.
 *
 * It is a thin shell: [NarrationSession] owns the audio and the state, and this
 * service mirrors that state into a [MediaSessionCompat] and a MediaStyle
 * notification, and routes button presses back. Media buttons and headset
 * controls arrive through the same session, so they work for free.
 *
 * The [NarrationSession] is started by whoever opens playback (the reader); this
 * service simply attaches to it and goes to the foreground.
 */
@AndroidEntryPoint
class NarrationService : Service() {

    @Inject
    lateinit var session: NarrationSession

    private val scope = CoroutineScope(SupervisorJob())
    private lateinit var mediaSession: MediaSessionCompat
    private var sleepTimerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        mediaSession = MediaSessionCompat(this, "SkaldNarration").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { session.play() }
                override fun onPause() { session.pause() }
                override fun onSkipToNext() { session.next() }
                override fun onSkipToPrevious() { session.previous() }
                override fun onStop() { stopPlayback() }
                override fun onMediaButtonEvent(intent: Intent): Boolean {
                    val key = IntentCompatKeyEvent(intent)
                    if (key?.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE &&
                        key.action == KeyEvent.ACTION_DOWN
                    ) {
                        session.togglePlayPause()
                        return true
                    }
                    return super.onMediaButtonEvent(intent)
                }
            })
            isActive = true
        }

        // Reflect playback state into the notification as it changes.
        scope.launch {
            session.state.collectLatest { state ->
                updateMediaSession(state)
                val notification = buildNotification(state)
                when (state.status) {
                    NarrationStatus.PLAYING, NarrationStatus.PREPARING ->
                        startForegroundCompat(notification)
                    NarrationStatus.PAUSED ->
                        NotificationManagerCompat.from(this@NarrationService)
                            .notifySafely(notification)
                    NarrationStatus.IDLE, NarrationStatus.ENDED -> stopPlayback()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> session.togglePlayPause()
            ACTION_NEXT -> session.next()
            ACTION_PREVIOUS -> session.previous()
            ACTION_STOP -> stopPlayback()
            ACTION_SLEEP -> startSleepTimer(intent.getIntExtra(EXTRA_SLEEP_MINUTES, 0))
            else -> MediaButtonReceiver.handleIntent(mediaSession, intent)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        sleepTimerJob?.cancel()
        mediaSession.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun stopPlayback() {
        session.stop()
        sleepTimerJob?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Pause playback after [minutes]; 0 cancels a running timer. */
    private fun startSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) return
        sleepTimerJob = scope.launch {
            delay(minutes.toLong() * 60_000L)
            session.pause()
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateMediaSession(state: NarrationState) {
        val playbackState = when (state.status) {
            NarrationStatus.PLAYING -> PlaybackStateCompat.STATE_PLAYING
            NarrationStatus.PAUSED -> PlaybackStateCompat.STATE_PAUSED
            NarrationStatus.PREPARING -> PlaybackStateCompat.STATE_BUFFERING
            else -> PlaybackStateCompat.STATE_STOPPED
        }
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(playbackState, state.index.toLong(), state.speedForState())
                .build()
        )
    }

    private fun buildNotification(state: NarrationState): Notification {
        val playing = state.status == NarrationStatus.PLAYING
        val contentIntent = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.tts_playing))
            .setContentText(state.text.take(80))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(
                android.R.drawable.ic_media_previous,
                getString(R.string.tts_previous),
                action(ACTION_PREVIOUS)
            )
            .addAction(
                if (playing) android.R.drawable.ic_media_pause
                else android.R.drawable.ic_media_play,
                getString(if (playing) R.string.tts_pause else R.string.tts_play),
                action(ACTION_TOGGLE)
            )
            .addAction(
                android.R.drawable.ic_media_next,
                getString(R.string.tts_next),
                action(ACTION_NEXT)
            )
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
                    .setShowCancelButton(true)
                    .setCancelButtonIntent(action(ACTION_STOP))
            )
            .setDeleteIntent(action(ACTION_STOP))
            .build()
    }

    private fun action(name: String): PendingIntent {
        val intent = Intent(this, NarrationService::class.java).setAction(name)
        return PendingIntent.getService(
            this, name.hashCode(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.tts_playback_channel),
            NotificationManager.IMPORTANCE_LOW
        ).apply { setShowBadge(false) }
        NotificationManagerCompat.from(this).createNotificationChannel(channel)
    }

    private fun NotificationManagerCompat.notifySafely(notification: Notification) {
        runCatching { notify(NOTIFICATION_ID, notification) }
    }

    private fun NarrationState.speedForState(): Float =
        if (status == NarrationStatus.PLAYING) 1f else 0f

    @Suppress("DEPRECATION")
    private fun IntentCompatKeyEvent(intent: Intent): KeyEvent? =
        intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)

    companion object {
        private const val CHANNEL_ID = "tts_playback"
        private const val NOTIFICATION_ID = 4022

        const val ACTION_TOGGLE = "com.skald.action.TOGGLE"
        const val ACTION_NEXT = "com.skald.action.NEXT"
        const val ACTION_PREVIOUS = "com.skald.action.PREVIOUS"
        const val ACTION_STOP = "com.skald.action.STOP_PLAYBACK"
        const val ACTION_SLEEP = "com.skald.action.SLEEP"
        const val EXTRA_SLEEP_MINUTES = "sleep_minutes"
    }
}
