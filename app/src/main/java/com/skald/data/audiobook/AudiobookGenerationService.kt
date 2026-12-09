/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.skald.R
import com.skald.data.local.room.BookDatabase
import com.skald.domain.audiobook.AudiobookProgress
import com.skald.domain.audiobook.AudiobookStatus
import com.skald.domain.tts.TtsEngineId
import com.skald.presentation.mascot.MascotOperation
import com.skald.presentation.mascot.MascotStatusController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Renders a book to audio files in the foreground so tens of minutes of
 * synthesis are not killed the moment the user leaves the app, and shows the
 * progress in the shade.
 *
 * The service is a thin shell, exactly like the model download and analysis
 * services: [AudiobookGenerator] owns the actual rendering and the persisted
 * state; this only keeps the process alive, mirrors the generator's progress
 * into a notification and routes the cancel button back.
 *
 * One book at a time — a second generation request while one is running is
 * ignored rather than queued, since two books synthesizing simultaneously on a
 * phone heats it for no benefit.
 */
@AndroidEntryPoint
class AudiobookGenerationService : Service() {

    @Inject
    lateinit var generator: AudiobookGenerator

    @Inject
    lateinit var database: BookDatabase

    @Inject
    lateinit var mascotStatus: MascotStatusController

    private var mascotToken: Long? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var generationJob: Job? = null

    @Volatile
    private var currentBookId: Int? = null

    @Volatile
    private var stopping = false

    private var lastNotified: AudiobookNotificationKey? = null

    /**
     * Wake lock to keep the CPU running during generation when screen is off.
     */
    private var wakeLock: android.os.PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        scope.launch {
            generator.progress.collect { progress ->
                progress ?: return@collect
                _active.value = progress
                when (progress.status) {
                    AudiobookStatus.GENERATING -> if (mascotToken == null) {
                        mascotToken = mascotStatus.begin(MascotOperation.AUDIOBOOK)
                    }
                    AudiobookStatus.COMPLETE -> mascotToken?.let {
                        mascotStatus.success(it)
                        mascotToken = null
                    }
                    AudiobookStatus.FAILED -> mascotToken?.let {
                        mascotStatus.error(it)
                        mascotToken = null
                    }
                    AudiobookStatus.PAUSED -> mascotToken?.let {
                        mascotStatus.cancel(it)
                        mascotToken = null
                    }
                }
                // NotificationManager is a Binder call; the generator publishes per
                // sentence, so only post when something the user can see changed.
                val key = AudiobookNotificationKey.of(progress)
                if (!stopping && key != lastNotified) {
                    lastNotified = key
                    notify(progress)
                    if (progress.status == AudiobookStatus.GENERATING) renewWakeLock()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A startForegroundService() delivery must enter the foreground before
        // action/ID validation or any asynchronous resume work.
        stopping = false
        val activeProgress = _active.value
        if (generationJob?.isActive == true && activeProgress != null) {
            startForegroundWith(notification(activeProgress))
        } else {
            startForegroundWith(idleNotification())
        }
        when (intent?.action) {
            ACTION_CANCEL -> {
                val bookId = intent.getIntExtra(EXTRA_BOOK_ID, -1)
                cancelGeneration(bookId)
                if (currentBookId == null) stopIfDone()
                return START_NOT_STICKY
            }
            ACTION_RESUME_ALL -> {
                resumeAbandonedFromDb()
                return START_STICKY
            }
        }

        if (intent == null) {
            // The system restarted us (START_STICKY) after reclaiming the
            // process: pick up whatever was left mid-render.
            resumeAbandonedFromDb()
            return START_STICKY
        }
        val bookId = intent.getIntExtra(EXTRA_BOOK_ID, -1)
        if (bookId == -1) {
            stopIfDone()
            return START_NOT_STICKY
        }
        if (generationJob?.isActive == true) {
            _active.value?.let { startForegroundWith(notification(it)) }
            return START_NOT_STICKY
        }

        stopping = false
        acquireWakeLock()
        startForegroundWith(
            notification(
                AudiobookProgress(
                    bookId = bookId,
                    status = AudiobookStatus.GENERATING,
                    completedChapters = 0,
                    chapterCount = 0,
                    updatedAt = System.currentTimeMillis()
                )
            )
        )
        currentBookId = bookId
        val engineId = intent.getStringExtra(EXTRA_ENGINE_ID)
            ?.let { runCatching { TtsEngineId.valueOf(it) }.getOrNull() }
        val startChapterIndex = intent.getIntExtra(EXTRA_START_CHAPTER, 0)
        val bufferChapters = intent.getIntExtra(EXTRA_BUFFER_CHAPTERS, 0)
        generationJob = scope.launch {
            try {
                generator.generate(bookId, engineId, startChapterIndex, bufferChapters)
            } catch (e: CancellationException) {
                // User cancellation; the generator already marked PAUSED.
            } catch (t: Throwable) {
                // Something unexpected escaped the generator's own handling;
                // surface it rather than vanishing silently.
                android.util.Log.e(TAG, "generation crashed", t)
                notifyFailure(bookId)
            }
            stopIfDone()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopping = true
        mascotToken?.let {
            mascotStatus.cancel(it)
            mascotToken = null
        }
        scope.cancel()
        releaseWakeLock()
        runCatching { NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID) }
        super.onDestroy()
    }

    /** Stop one book's generation, leaving its persisted state resumable. */
    private fun cancelGeneration(bookId: Int) {
        if (bookId != currentBookId) return
        generationJob?.cancel()
    }

    private fun stopIfDone() {
        currentBookId = null
        generator.clear()
        _active.value = null
        stopping = true
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun resumeAbandonedFromDb() {
        acquireWakeLock()
        startForegroundWith(idleNotification())
        scope.launch {
            database.audiobookDao.getAbandoned().forEach { row ->
                if (row.bookId != currentBookId && generationJob?.isActive != true) {
                    startForegroundWith(
                        notification(
                            AudiobookProgress(
                                bookId = row.bookId,
                                status = AudiobookStatus.GENERATING,
                                completedChapters = 0,
                                chapterCount = 0,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    )
                    currentBookId = row.bookId
                    generationJob = scope.launch {
                        try {
                            generator.generate(row.bookId)
                        } catch (e: CancellationException) {
                            // Explicit cancel while resuming; stay paused.
                        } catch (t: Throwable) {
                            android.util.Log.e(TAG, "generation crashed", t)
                            notifyFailure(row.bookId)
                        }
                        stopIfDone()
                    }
                }
            }
            // Nothing abandoned, or the loop already stopped the service.
            if (currentBookId == null) {
                stopping = true
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private suspend fun notify(progress: AudiobookProgress) {
        when (progress.status) {
            AudiobookStatus.FAILED -> notifyFailure(progress.bookId)
            else -> notify(notification(progress))
        }
    }

    private fun notify(notification: android.app.Notification) {
        if (stopping) return
        runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification) }
    }

    private suspend fun notifyFailure(bookId: Int) {
        val row = runCatching { database.audiobookDao.getForBook(bookId) }.getOrNull()
        val message = row?.error ?: getString(R.string.audiobook_generation_failed)
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.audiobook_failed_title))
            .setContentText(message)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID + 1, notification) }
    }

    private fun notification(progress: AudiobookProgress): android.app.Notification {
        val title = if (progress.chapterCount > 0) {
            getString(
                R.string.audiobook_notification_progress,
                (progress.completedChapters + 1).coerceAtMost(progress.chapterCount),
                progress.chapterCount
            )
        } else {
            getString(R.string.audiobook_notification_starting)
        }
        val cancel = PendingIntent.getService(
            this,
            progress.bookId,
            Intent(this, AudiobookGenerationService::class.java)
                .setAction(ACTION_CANCEL)
                .putExtra(EXTRA_BOOK_ID, progress.bookId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(getString(R.string.audiobook_notification_percent, progress.percent))
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progress.percent, progress.percent == 0)
            .addAction(0, getString(R.string.cancel), cancel)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun idleNotification(): android.app.Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.audiobook_notification_starting))
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    private fun startForegroundWith(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /**
     * Acquire a partial wake lock to keep CPU running during generation.
     * Must be paired with [releaseWakeLock].
     */
    private fun acquireWakeLock() {
        if (wakeLock == null) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AudiobookGenerationService::WakeLock")
                .apply { setReferenceCounted(false) }
        }
        renewWakeLock()
    }

    /**
     * Timed and renewed on visible progress: a generator parked in its buffer
     * wait (or wedged) stops renewing, so the CPU lock lapses instead of
     * draining the battery for as long as the service lives.
     */
    private fun renewWakeLock() {
        wakeLock?.acquire(WAKE_LOCK_TIMEOUT_MS)
    }

    /**
     * Release the wake lock acquired by [acquireWakeLock].
     */
    private fun releaseWakeLock() {
        wakeLock?.run {
            if (isHeld) release()
            wakeLock = null
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.audiobook_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            )
        )
    }

    companion object {
        private const val TAG = "AudiobookGenerationService"
        private const val CHANNEL_ID = "audiobook_generation"
        // After ModelDownloadService (4021), NarrationService (4022) and
        // NovelAnalysisService (4023).
        private const val NOTIFICATION_ID = 4024
        private const val WAKE_LOCK_TIMEOUT_MS = 10 * 60 * 1000L
        private const val EXTRA_BOOK_ID = "book_id"
        private const val EXTRA_ENGINE_ID = "engine_id"
        private const val EXTRA_START_CHAPTER = "start_chapter"
        private const val EXTRA_BUFFER_CHAPTERS = "buffer_chapters"
        private const val ACTION_CANCEL = "com.skald.action.CANCEL_AUDIOBOOK_GENERATION"
        private const val ACTION_RESUME_ALL = "com.skald.action.RESUME_AUDIOBOOK_GENERATION"

        private val _active = kotlinx.coroutines.flow.MutableStateFlow<AudiobookProgress?>(null)

        /** What the service is rendering right now, for any screen that wants to show it. */
        val active: kotlinx.coroutines.flow.StateFlow<AudiobookProgress?> =
            _active.asStateFlow()

        fun generate(
            context: Context,
            bookId: Int,
            engineId: TtsEngineId? = null,
            startChapterIndex: Int = 0,
            bufferChapters: Int = 0
        ) {
            val intent = Intent(context, AudiobookGenerationService::class.java)
                .putExtra(EXTRA_BOOK_ID, bookId)
                .putExtra(EXTRA_START_CHAPTER, startChapterIndex)
                .putExtra(EXTRA_BUFFER_CHAPTERS, bufferChapters)
            if (engineId != null) intent.putExtra(EXTRA_ENGINE_ID, engineId.name)
            runCatching { context.startForegroundService(intent) }
        }

        fun resumeAll(context: Context) {
            val intent = Intent(context, AudiobookGenerationService::class.java)
                .setAction(ACTION_RESUME_ALL)
            runCatching { context.startForegroundService(intent) }
        }

        fun cancel(context: Context, bookId: Int) {
            val intent = Intent(context, AudiobookGenerationService::class.java)
                .setAction(ACTION_CANCEL)
                .putExtra(EXTRA_BOOK_ID, bookId)
            runCatching { context.startService(intent) }
        }
    }
}

/** What the notification shows; equal keys mean a repost would change nothing. */
internal data class AudiobookNotificationKey(
    val bookId: Int,
    val status: AudiobookStatus,
    val percent: Int,
    val completedChapters: Int,
    val chapterCount: Int,
    val currentChapter: Int
) {
    companion object {
        fun of(progress: AudiobookProgress) = AudiobookNotificationKey(
            bookId = progress.bookId,
            status = progress.status,
            percent = (progress.fraction * 100).toInt(),
            completedChapters = progress.completedChapters,
            chapterCount = progress.chapterCount,
            currentChapter = progress.currentChapter
        )
    }
}
