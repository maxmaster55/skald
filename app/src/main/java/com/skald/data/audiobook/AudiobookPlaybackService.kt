/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.media.session.MediaButtonReceiver
import com.skald.R
import com.skald.data.tts.playback.PlaybackAudioFocus
import com.skald.domain.audiobook.AudiobookPlaybackState
import com.skald.domain.audiobook.AudiobookPlaybackStatus
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps generated-audiobook playback alive when the app is backgrounded, with
 * the standard media notification and lock-screen controls.
 *
 * This is the sibling of [com.skald.data.tts.playback.NarrationService]: same
 * shape — the player owns the audio and state, this service mirrors that state
 * into a [MediaSessionCompat] and a MediaStyle notification and routes button
 * presses back. Live narration and generated playback each have their own
 * session; only one is active at a time because our UI stops one before
 * starting the other.
 */
@AndroidEntryPoint
class AudiobookPlaybackService : Service() {

    @Inject
    lateinit var player: AudiobookPlayer

    private val scope = CoroutineScope(SupervisorJob())
    private lateinit var mediaSession: MediaSessionCompat

    private var artwork: Bitmap? = null
    private var artworkUri: android.net.Uri? = null
    private var lastMetadataBookId: Int = -1
    private var lastMetadataChapter: Int = Int.MIN_VALUE

    /**
     * The player's initial state is STOPPED, and the collector below sees it
     * first. Treating that as "playback ended" would stop the service before
     * the book is even loaded, so STOPPED only counts once playback has been
     * seen active.
     */
    private var seenActive = false
    private var lastNotifiedShape: AudiobookPlaybackState? = null

    private val audioFocus by lazy {
        PlaybackAudioFocus(
            context = this,
            onPause = {
                val wasPlaying = player.state.value.status == AudiobookPlaybackStatus.PLAYING
                if (wasPlaying) player.pause()
                wasPlaying
            },
            onResume = { player.play() }
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        mediaSession = MediaSessionCompat(this, "SkaldAudiobook").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { player.play() }
                override fun onPause() { player.pause() }
                override fun onSkipToNext() { player.nextChapter() }
                override fun onSkipToPrevious() { player.previousChapter() }
                override fun onSeekTo(pos: Long) { player.seekToMs(pos) }
                override fun onStop() { stopPlayback() }
            })
            isActive = true
        }

        scope.launch {
            player.state.collectLatest { state ->
                updateMetadata(state)
                updateMediaSession(state)
                // The player now ticks positionMs twice a second. The media
                // session needs that (it extrapolates from it), but nothing in
                // the notification shows position, so rebuilding and re-posting
                // it for a pure position tick would be wasted binder traffic.
                val shape = state.copy(positionMs = 0L)
                if (shape == lastNotifiedShape) return@collectLatest
                lastNotifiedShape = shape
                val notification = buildNotification(state)
                when (state.status) {
                    AudiobookPlaybackStatus.PLAYING,
                    AudiobookPlaybackStatus.LOADING -> {
                        seenActive = true
                        audioFocus.acquire()
                        startForegroundCompat(notification)
                    }
                    AudiobookPlaybackStatus.PAUSED -> {
                        seenActive = true
                        NotificationManagerCompat.from(this@AudiobookPlaybackService)
                            .notifySafely(notification)
                    }
                    AudiobookPlaybackStatus.STOPPED -> if (seenActive) stopPlayback()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat(buildNotification(player.state.value))
        when (intent?.action) {
            ACTION_TOGGLE -> player.togglePlayPause()
            ACTION_NEXT -> player.nextChapter()
            ACTION_PREVIOUS -> player.previousChapter()
            ACTION_STOP -> stopPlayback()
            else -> MediaButtonReceiver.handleIntent(mediaSession, intent)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        audioFocus.release()
        artwork = null
        artworkUri = null
        mediaSession.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun stopPlayback() {
        // Stopping the service alone leaves the MediaPlayer running unheard
        // of; stop() also persists the listening position. Idempotent when the
        // player is already stopped (it just re-publishes the default state).
        player.stop()
        audioFocus.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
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

    private fun updateMediaSession(state: AudiobookPlaybackState) {
        val playbackState = when (state.status) {
            AudiobookPlaybackStatus.PLAYING -> PlaybackStateCompat.STATE_PLAYING
            AudiobookPlaybackStatus.PAUSED -> PlaybackStateCompat.STATE_PAUSED
            AudiobookPlaybackStatus.LOADING -> PlaybackStateCompat.STATE_BUFFERING
            else -> PlaybackStateCompat.STATE_STOPPED
        }
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SEEK_TO or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(playbackState, state.positionMs, playbackSpeed(state))
                .build()
        )
    }

    /** Title is the chapter and artist is the book, like any audiobook player. */
    private fun updateMetadata(state: AudiobookPlaybackState) {
        if (!state.isActive) return
        if (state.bookId == lastMetadataBookId && state.chapterIndex == lastMetadataChapter) return
        lastMetadataBookId = state.bookId
        lastMetadataChapter = state.chapterIndex

        val artwork = loadArtwork(state)
        mediaSession.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(
                    MediaMetadataCompat.METADATA_KEY_TITLE,
                    state.chapterTitle.ifBlank { state.bookTitle }
                )
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, state.bookTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, state.bookTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, state.bookTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, state.chapterTitle)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, state.durationMs)
                .apply {
                    artwork?.let {
                        putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it)
                        putBitmap(MediaMetadataCompat.METADATA_KEY_ART, it)
                    }
                }
                .build()
        )
    }

    private fun loadArtwork(state: AudiobookPlaybackState): Bitmap? {
        val uri = state.coverUri ?: return null
        if (uri == artworkUri) return artwork
        val decoded = runCatching {
            contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(
                    input,
                    null,
                    BitmapFactory.Options().apply { inSampleSize = ARTWORK_SAMPLE_SIZE }
                )
            }
        }.getOrNull()
        artworkUri = uri
        artwork = decoded
        return decoded
    }

    private fun buildNotification(state: AudiobookPlaybackState): Notification {
        val playing = state.status == AudiobookPlaybackStatus.PLAYING
        val contentIntent = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(state.bookTitle.ifBlank { getString(R.string.audiobook_playing) })
            .setContentText(state.chapterTitle)
            .setLargeIcon(artwork)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(
                R.drawable.ic_skip_previous,
                getString(R.string.tts_previous),
                action(ACTION_PREVIOUS)
            )
            .addAction(
                if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                getString(if (playing) R.string.tts_pause else R.string.tts_play),
                action(ACTION_TOGGLE)
            )
            .addAction(
                R.drawable.ic_skip_next,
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
        val intent = Intent(this, AudiobookPlaybackService::class.java).setAction(name)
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

    /** A stopped transport reports 0, so system UIs do not advance the scrubber. */
    private fun playbackSpeed(state: AudiobookPlaybackState): Float =
        if (state.status == AudiobookPlaybackStatus.PLAYING) state.speed else 0f

    companion object {
        private const val CHANNEL_ID = "audiobook_playback"
        private const val NOTIFICATION_ID = 4032

        private const val ACTION_TOGGLE = "com.skald.action.AUDIOBOOK_TOGGLE"
        private const val ACTION_NEXT = "com.skald.action.AUDIOBOOK_NEXT"
        private const val ACTION_PREVIOUS = "com.skald.action.AUDIOBOOK_PREVIOUS"
        private const val ACTION_STOP = "com.skald.action.AUDIOBOOK_STOP"

        private const val ARTWORK_SAMPLE_SIZE = 2

        fun start(context: Context) {
            val intent = Intent(context, AudiobookPlaybackService::class.java)
            runCatching { context.startForegroundService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, AudiobookPlaybackService::class.java)
                .setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
        }
    }
}