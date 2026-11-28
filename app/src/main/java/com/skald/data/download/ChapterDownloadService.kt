/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.download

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
import com.skald.core.log.logE
import com.skald.domain.repository.BookRepository
import com.skald.presentation.library.LibraryScreen
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the service is fetching right now, for any screen that wants to show it. */
data class ChapterDownloadProgress(
    val bookId: Int,
    val bookTitle: String = "",
    val total: Int,
    val done: Int,
    /** Chapter position currently in flight, or null between chapters. */
    val currentPosition: Int? = null
) {
    val percent: Int get() = if (total > 0) (done * 100 / total).coerceIn(0, 100) else 0
}

/**
 * Downloads a batch of chapters in the foreground, the same reason
 * [com.skald.data.audiobook.AudiobookGenerationService] exists: fetching
 * hundreds of chapters over the network takes minutes, and a plain
 * `viewModelScope` coroutine dies the moment the user backs out of the screen
 * that started it. This keeps the process alive, shows progress in the shade,
 * and routes the notification's cancel button back to [ChapterDownloader].
 *
 * One book at a time — a second batch while one is running is ignored rather
 * than queued, matching the audiobook service.
 */
private const val TAG = "ChapterDownloadService"

@AndroidEntryPoint
class ChapterDownloadService : Service() {

    @Inject
    lateinit var downloader: ChapterDownloader

    @Inject
    lateinit var bookRepository: BookRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    @Volatile
    private var currentBookId: Int? = null

    @Volatile
    private var stopping = false

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        scope.launch {
            _active.collect { progress ->
                if (progress != null) notify(progress)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopping = false
        when (intent?.action) {
            ACTION_CANCEL -> {
                val bookId = intent.getIntExtra(EXTRA_BOOK_ID, -1)
                if (bookId == currentBookId) job?.cancel()
                return START_NOT_STICKY
            }
        }

        val bookId = intent?.getIntExtra(EXTRA_BOOK_ID, -1) ?: -1
        val positions = intent?.getIntArrayExtra(EXTRA_POSITIONS)?.toList().orEmpty()
        if (bookId == -1 || positions.isEmpty()) {
            stopIfDone()
            return START_NOT_STICKY
        }
        if (job?.isActive == true) {
            // Already busy with a batch — this one waits for the next tap
            // rather than interleaving writes with the one in flight.
            _active.value?.let { startForegroundWith(notification(it)) }
            return START_NOT_STICKY
        }

        acquireWakeLock()
        currentBookId = bookId
        _active.value = ChapterDownloadProgress(bookId = bookId, total = positions.size, done = 0)
        startForegroundWith(notification(_active.value!!))

        job = scope.launch {
          // finally: the service and wake lock are always released, even on
          // an unexpected throwable.
          try {
            runCatching { bookRepository.getBook(bookId).getOrNull()?.title }
                .getOrNull()
                ?.let { title -> _active.update { it?.copy(bookTitle = title) } }

            val online = downloader.onlineBookFor(bookId)
            if (online != null) {
                try {
                    downloader.download(
                        book = online,
                        positions = positions,
                        skipFailures = positions.size > 1,
                        onChapter = { at ->
                            _active.update { it?.copy(currentPosition = at) }
                        },
                        onDownloaded = { _ ->
                            _active.update { it?.copy(done = (it.done + 1).coerceAtMost(it.total)) }
                        }
                    )
                    LibraryScreen.refreshListChannel.trySend(0)
                } catch (e: CancellationException) {
                    // User cancelled from the notification; already-downloaded
                    // chapters stay downloaded, same as any partial batch.
                } catch (e: Exception) {
                    // The scope has no exception handler, so anything else
                    // (disk full, parse error) would crash the whole app.
                    logE(TAG, "Chapter download failed: ${e.message}")
                }
            }
          } finally {
            stopIfDone()
          }
        }
        // Not sticky: a system restart redelivers a null intent, which carries
        // no book or positions, so there is nothing to resume.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopping = true
        scope.cancel()
        releaseWakeLock()
        runCatching { NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID) }
        super.onDestroy()
    }

    private fun stopIfDone() {
        currentBookId = null
        _active.value = null
        stopping = true
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notify(progress: ChapterDownloadProgress) {
        if (stopping) return
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification(progress))
        }
    }

    private fun notification(progress: ChapterDownloadProgress): android.app.Notification {
        val cancel = PendingIntent.getService(
            this,
            progress.bookId,
            Intent(this, ChapterDownloadService::class.java)
                .setAction(ACTION_CANCEL)
                .putExtra(EXTRA_BOOK_ID, progress.bookId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(progress.bookTitle.ifBlank { getString(R.string.chapter_download_notification_starting) })
            .setContentText(
                getString(R.string.chapter_download_notification_progress, progress.done, progress.total)
            )
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(progress.total, progress.done, false)
            .addAction(0, getString(R.string.cancel), cancel)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun startForegroundWith(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "ChapterDownloadService::WakeLock"
            )
            wakeLock?.acquire()
        }
    }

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
                getString(R.string.chapter_download_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            )
        )
    }

    companion object {
        private const val CHANNEL_ID = "chapter_downloads"
        // After ModelDownloadService (4021), NarrationService (4022),
        // NovelAnalysisService (4023) and AudiobookGenerationService (4024).
        private const val NOTIFICATION_ID = 4025
        private const val EXTRA_BOOK_ID = "book_id"
        private const val EXTRA_POSITIONS = "positions"
        private const val ACTION_CANCEL = "com.skald.action.CANCEL_CHAPTER_DOWNLOAD"

        private val _active = MutableStateFlow<ChapterDownloadProgress?>(null)
        val active: StateFlow<ChapterDownloadProgress?> = _active.asStateFlow()

        fun download(context: Context, bookId: Int, positions: List<Int>) {
            if (positions.isEmpty()) return
            val intent = Intent(context, ChapterDownloadService::class.java)
                .putExtra(EXTRA_BOOK_ID, bookId)
                .putExtra(EXTRA_POSITIONS, positions.toIntArray())
            runCatching { context.startForegroundService(intent) }
        }

        fun cancel(context: Context, bookId: Int) {
            val intent = Intent(context, ChapterDownloadService::class.java)
                .setAction(ACTION_CANCEL)
                .putExtra(EXTRA_BOOK_ID, bookId)
            runCatching { context.startService(intent) }
        }
    }
}
