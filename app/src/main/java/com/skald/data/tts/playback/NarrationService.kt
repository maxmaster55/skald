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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.IBinder
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.media.session.MediaButtonReceiver
import com.skald.R
import com.skald.presentation.main.MainActivity
import com.skald.presentation.widget.BotWidgetProvider
import com.skald.presentation.widget.NarrationPlaybackBridge
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    private val audioFocus by lazy {
        PlaybackAudioFocus(
            context = this,
            onPause = {
                val wasPlaying = session.state.value.status == NarrationStatus.PLAYING
                if (wasPlaying) session.pause()
                wasPlaying
            },
            onResume = { session.play() }
        )
    }

    private var artwork: Bitmap? = null
    private var artworkUri: android.net.Uri? = null
    private var lastMetadataBookId: Int = -1
    private var lastMetadataChapter: Int = Int.MIN_VALUE

    /**
     * What the notification last showed. The player emits a new state for
     * every playback-head tick (~10 per second); rebuilding and re-posting the
     * foreground notification for each one burned CPU in SystemUI and ran into
     * the platform's per-app notification rate limit, which sheds updates —
     * including the play/pause icon change that actually matters.
     */
    private var lastNotificationKey: NotificationKey? = null

    /** The media-session state last published, for [updateMediaSession]. */
    private var lastSessionState: Int = -1
    private var lastSessionSpeed: Float = -1f
    private var lastSessionPositionMs: Long = 0
    private var lastSessionAtMs: Long = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        createErrorChannel()
        mediaSession = MediaSessionCompat(this, "SkaldNarration").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { session.play() }
                override fun onPause() { session.pause() }
                // Skip means a chapter here, not a sentence: a lock-screen
                // press should move somewhere the listener can recognise.
                override fun onSkipToNext() { session.nextChapter() }
                override fun onSkipToPrevious() { session.previousChapter() }
                override fun onSeekTo(pos: Long) { session.seekToMs(pos) }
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
                updateMetadata(state)
                updateMediaSession(state)
                // The home-screen widget mirrors the app bot: happy while a
                // book is actually being read aloud, idle otherwise.
                // Use audibleIndex (audio track playback head) rather than
                // status == PLAYING (synthesis running), so the bot only
                // wears the narrating face when audio is actually audible.
                val playing = state.audibleIndex >= 0
                // Published for every bot in the app, not just the widget: the
                // pill and any other companion wear the speaking face and the
                // current voice's color from here.
                NarrationPlaybackBridge.speaker = state.speaker.takeIf { playing }
                if (NarrationPlaybackBridge.isPlaying != playing) {
                    NarrationPlaybackBridge.isPlaying = playing
                    BotWidgetProvider.refresh(this@NarrationService)
                }
                val key = NotificationKey(
                    status = state.status,
                    bookTitle = state.bookTitle,
                    chapterTitle = state.chapterTitle,
                    author = state.author,
                    artwork = artwork
                )
                if (key == lastNotificationKey) return@collectLatest
                lastNotificationKey = key
                val notification = buildNotification(state)
                when (state.status) {
                    NarrationStatus.PLAYING, NarrationStatus.PREPARING -> {
                        audioFocus.acquire()
                        startForegroundCompat(notification)
                    }
                    NarrationStatus.PAUSED ->
                        NotificationManagerCompat.from(this@NarrationService)
                            .notifySafely(notification)
                    // IDLE is also the state before the first sentence is ready,
                    // so it must not tear the service down — only a finished book
                    // (ENDED), a failed start (ERROR), or an explicit stop does that.
                    NarrationStatus.ENDED -> stopPlayback()
                    // A failure must stay visible: post a standalone dismissible
                    // error card carrying the reason, THEN tear the media surface
                    // down. Tearing down first (the old behaviour) removed every
                    // trace of the failure within one frame — the session's ERROR
                    // state survives here on purpose, so the in-app player banner
                    // keeps showing it too.
                    NarrationStatus.ERROR -> {
                        postErrorNotification(state)
                        stopImmediately()
                    }
                    NarrationStatus.IDLE -> NotificationManagerCompat.from(this@NarrationService).notifySafely(notification)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must go foreground synchronously: startForegroundService() gives us a
        // few seconds to call startForeground(), and the engine load that leads
        // to a PLAYING state is far slower than that. Post an initial
        // notification now and let the state observer refine it.
        startForegroundCompat(buildNotification(session.state.value))

        when (intent?.action) {
            ACTION_TOGGLE -> session.togglePlayPause()
            ACTION_NEXT -> session.nextChapter()
            ACTION_PREVIOUS -> session.previousChapter()
            ACTION_STOP -> stopPlayback()
            ACTION_SLEEP -> startSleepTimer(intent.getIntExtra(EXTRA_SLEEP_MINUTES, 0))
            // A START_STICKY restart can arrive with a null intent (the process
            // was killed while the book was playing); media button events cannot
            // ride along on a null intent, and handling one would crash.
            null -> Unit
            else -> MediaButtonReceiver.handleIntent(mediaSession, intent)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopImmediately()
        artwork = null
        artworkUri = null
        if (NarrationPlaybackBridge.isPlaying) {
            NarrationPlaybackBridge.isPlaying = false
            BotWidgetProvider.refresh(this)
        }
        mediaSession.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun stopPlayback() {
        session.stop()
        sleepTimerJob?.cancel()
        audioFocus.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopImmediately() {
        session.stopImmediately()
        sleepTimerJob?.cancel()
        audioFocus.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * A dismissible failure card, separate from the media notification id so
     * tearing the media surface down cannot take it with it. It names the
     * reason and opens the player when tapped.
     */
    private fun postErrorNotification(state: NarrationState) {
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .setAction(ACTION_OPEN_PLAYER)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(this, ERROR_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.tts_failed_title))
            .setContentText(state.errorMessage?.ifBlank { null } ?: getString(R.string.tts_failed_generic))
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(state.errorMessage ?: getString(R.string.tts_failed_generic))
            )
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .build()
        NotificationManagerCompat.from(this).notify(ERROR_NOTIFICATION_ID, notification)
    }

    private fun createErrorChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannel(
                ERROR_CHANNEL_ID,
                // Its own name: two channel rows both reading "Narration
                // playback" cannot be told apart in system notification
                // settings, which is the whole point of splitting them.
                getString(R.string.tts_playback_errors_channel),
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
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
        val speed = state.playbackSpeed()
        // Media controllers extrapolate the position from the last published
        // one and the speed, so a steady playback tick needs no update. Publish
        // only on a state or speed change, or when the real position drifts
        // from that extrapolation (a seek, a chapter change, a synthesis stall).
        val now = SystemClock.elapsedRealtime()
        val expectedMs = lastSessionPositionMs + ((now - lastSessionAtMs) * lastSessionSpeed).toLong()
        if (playbackState == lastSessionState &&
            speed == lastSessionSpeed &&
            kotlin.math.abs(state.positionMs - expectedMs) < SESSION_DRIFT_TOLERANCE_MS
        ) {
            return
        }
        lastSessionState = playbackState
        lastSessionSpeed = speed
        lastSessionPositionMs = state.positionMs
        lastSessionAtMs = now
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
                // Position in milliseconds and the real playback speed. This
                // previously reported the *sentence index* as a millisecond
                // position and a hardcoded 1.0 speed, which is why system UIs
                // showed a scrubber pinned near zero that never moved.
                .setState(playbackState, state.positionMs, speed, now)
                .build()
        )
    }

    /**
     * What the lock screen, Bluetooth head unit and Wear tile read.
     *
     * No metadata was published at all before, so those surfaces had nothing but
     * a generic icon to show. Title is the chapter and artist is the book, which
     * is the mapping that makes an audiobook look right in a UI designed for
     * songs and albums.
     */
    private suspend fun updateMetadata(state: NarrationState) {
        if (!state.isActive) return
        if (state.bookId == lastMetadataBookId && state.chapterIndex == lastMetadataChapter) {
            return
        }
        lastMetadataBookId = state.bookId
        lastMetadataChapter = state.chapterIndex

        val artwork = loadArtwork(state)
        mediaSession.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(
                    MediaMetadataCompat.METADATA_KEY_TITLE,
                    state.chapterTitle.ifBlank { state.bookTitle }
                )
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, state.author)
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

    /**
     * The book's cover, downscaled.
     *
     * Cached per book because it is decoded on every metadata refresh otherwise,
     * and a full-resolution cover is several megabytes that the notification then
     * has to marshal across a binder on every update. Decoding happens off the
     * main thread: this runs inside the state collector, and a chapter change
     * must not jank the very UI it is reporting on.
     */
    private suspend fun loadArtwork(state: NarrationState): Bitmap? {
        val uri = state.coverUri ?: return null
        if (uri == artworkUri) return artwork

        val decoded = withContext(NonCancellable + Dispatchers.Default) {
            runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    BitmapFactory.decodeStream(
                        input,
                        null,
                        BitmapFactory.Options().apply { inSampleSize = ARTWORK_SAMPLE_SIZE }
                    )
                }
            }.getOrNull()
        }

        artworkUri = uri
        artwork = decoded
        return decoded
    }

    /**
     * A standard media notification: book, chapter, cover, transport.
     *
     * What it deliberately does *not* show is the sentence currently being
     * synthesized. That was the old content line, and it made the shade flicker
     * with a new string every couple of seconds while telling the user nothing
     * they could act on. Title/subtitle here match the media session's metadata
     * so the notification and the lock screen say the same thing.
     */
    private fun buildNotification(state: NarrationState): Notification {
        val playing = state.status == NarrationStatus.PLAYING
        // Tapping the shade lands on the full player rather than whatever screen
        // the app last happened to show — the notification is a media surface,
        // and a media surface opens the player. The launch mode delivers this
        // intent to the running MainActivity when it exists, and cold-starts it
        // otherwise.
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .setAction(ACTION_OPEN_PLAYER)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(state.bookTitle.ifBlank { getString(R.string.tts_playing) })
            .setContentText(state.chapterTitle.ifBlank { state.author })
            .setSubText(state.author.takeIf { it.isNotBlank() && state.chapterTitle.isNotBlank() })
            .setLargeIcon(artwork)
            .setSmallIcon(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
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
                    // Handing the session token to MediaStyle is what lets the
                    // platform draw the seek bar from the session's position and
                    // duration, rather than us drawing a second one.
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

    /**
     * A stopped transport reports 0, which is how system UIs know not to advance
     * the scrubber on their own between our updates.
     */
    private fun NarrationState.playbackSpeed(): Float =
        if (status == NarrationStatus.PLAYING) speed else 0f

    @Suppress("DEPRECATION")
    private fun IntentCompatKeyEvent(intent: Intent): KeyEvent? =
        intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)

    companion object {
        private const val CHANNEL_ID = "tts_playback"
        private const val ERROR_CHANNEL_ID = "tts_playback_errors"
        private const val NOTIFICATION_ID = 4022
        private const val ERROR_NOTIFICATION_ID = 4031

        const val ACTION_TOGGLE = "com.skald.action.TOGGLE"
        const val ACTION_NEXT = "com.skald.action.NEXT"
        const val ACTION_PREVIOUS = "com.skald.action.PREVIOUS"
        const val ACTION_STOP = "com.skald.action.STOP_PLAYBACK"
        const val ACTION_SLEEP = "com.skald.action.SLEEP"
        const val ACTION_OPEN_PLAYER = "com.skald.action.OPEN_PLAYER"
        const val EXTRA_SLEEP_MINUTES = "sleep_minutes"

        /** Covers are display-sized here, not print-sized. */
        private const val ARTWORK_SAMPLE_SIZE = 2

        /** How far the real position may drift from the session's extrapolation. */
        private const val SESSION_DRIFT_TOLERANCE_MS = 1_000L
    }

    /** Every input [buildNotification] reads; equal keys mean an identical notification. */
    private data class NotificationKey(
        val status: NarrationStatus,
        val bookTitle: String,
        val chapterTitle: String,
        val author: String,
        val artwork: Bitmap?
    )
}
