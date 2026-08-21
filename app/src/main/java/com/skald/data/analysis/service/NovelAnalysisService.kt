/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.service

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
import com.skald.core.log.logI
import com.skald.data.analysis.NovelAnalyzer
import com.skald.data.local.room.BookDatabase
import com.skald.data.settings.SettingsManager
import com.skald.domain.model.analysis.AnalysisProgress
import com.skald.domain.model.analysis.AnalysisStatus
import com.skald.presentation.mascot.MascotOperation
import com.skald.presentation.mascot.MascotStatusController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * Runs the analysis pipeline outside the reader's lifetime.
 *
 * A foreground service rather than a WorkManager job, matching how this app
 * already backgrounds long work (model downloads, narration playback). The
 * requirements that decided it: analysis must keep running the moment the user
 * leaves the reader — which is precisely when they close the app and Android
 * starts looking for processes to kill — and its progress must be visible while
 * it happens. That is a foreground service's job description, and reusing the
 * pattern already in the codebase means one notification style, one cancel
 * action, and no second scheduler to reason about.
 *
 * Books are queued and analysed one at a time. Two novels being embedded
 * simultaneously on a phone is slower than either alone and heats the device for
 * no benefit.
 */
@AndroidEntryPoint
class NovelAnalysisService : Service() {

    @Inject
    lateinit var analyzer: NovelAnalyzer

    @Inject
    lateinit var database: BookDatabase

    @Inject
    lateinit var settingsManager: SettingsManager

    @Inject
    lateinit var mascotStatus: MascotStatusController

    private var mascotToken: Long? = null

    // A coroutine scope with no dispatcher inherits Dispatchers.Default when
    // launched, while keeping the service's lifecycle job explicit.
    private val scope = CoroutineScope(SupervisorJob())
    private val queue = Channel<Int>(Channel.UNLIMITED)
    private var worker: Job? = null

    /**
     * The job running one book, kept apart from [worker] so that cancelling an
     * analysis does not also kill the consumer that reads the queue. Cancelling
     * the consumer and starting a replacement — which is what this used to do —
     * left two coroutines racing for the same channel.
     */
    private var analysisJob: Job? = null

    /**
     * Wake lock to keep the CPU running during analysis when screen is off.
     */
    private var wakeLock: android.os.PowerManager.WakeLock? = null

    /**
     * The book the worker is analysing right now. Read from the main thread
     * (onStartCommand) while the worker writes it, so it is volatile.
     */
    @Volatile
    private var currentBookId: Int? = null

    /**
     * Books stopped while they were still waiting in the queue. A Channel cannot
     * have an item removed from the middle, so cancellation records the id here
     * and the worker skips the book when it dequeues it. Thread-safe: written on
     * the main thread, read by the worker.
     */
    private val cancelled: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /**
     * Books the queue already holds or the worker is analysing. A resume fired
     * while the pipeline is alive (the user returning to the app, a sticky
     * restart) must not re-queue a book that is running or waiting, or it would
     * be analysed twice. Written on the main thread, read by the worker and the
     * resume coroutine, so it is a concurrent set.
     */
    private val pending: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /** Serializes queue claims with resume/cancel transitions. */
    private val queueLock = Any()

    /**
     * Set the moment the service decides to go away. Progress can still arrive
     * for a few hundred milliseconds after that while the analyzer reaches its
     * next cancellation point, and posting it would put a fresh ongoing
     * notification into the shade *after* the foreground state was released —
     * one that nothing would ever come back to clear.
     */
    @Volatile
    private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startWorker()
        scope.launch {
            analyzer.progress.collect { progress ->
                progress ?: return@collect
                _active.value = progress
                when (progress.status) {
                    AnalysisStatus.RUNNING -> if (mascotToken == null) {
                        mascotToken = mascotStatus.begin(MascotOperation.ANALYSIS)
                    }
                    AnalysisStatus.DONE -> mascotToken?.let {
                        mascotStatus.success(it)
                        mascotToken = null
                    }
                    AnalysisStatus.FAILED -> mascotToken?.let {
                        mascotStatus.error(it)
                        mascotToken = null
                    }
                    AnalysisStatus.CANCELLED -> mascotToken?.let {
                        mascotStatus.cancel(it)
                        mascotToken = null
                    }
                    else -> Unit
                }
                notifyProgress(progress)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every startForegroundService() delivery must enter the foreground
        // synchronously, including malformed and resume intents.
        stopping = false
        startForegroundWith(idleNotification())
        when (intent?.action) {
            ACTION_CANCEL -> {
                val bookId = intent.getIntExtra(EXTRA_BOOK_ID, -1)

                synchronized(queueLock) {
                    if (bookId == currentBookId) {
                        // Cancelling the book in flight. The analyzer marks the row
                        // CANCELLED itself, so no database write here; the worker
                        // continues past it and either analyses the next queued book
                        // or stops the service when the queue is empty.
                        analysisJob?.cancel()
                    } else if (bookId != -1) {
                        // A queued book: not running yet, so there is no job to
                        // cancel. Record it and the worker will skip it on dequeue.
                        cancelled.add(bookId)
                        pending.remove(bookId)
                    }
                }
                stopIfIdle()
                return START_NOT_STICKY
            }

            ACTION_RESUME_ALL -> {
                resumeUnfinishedFromDb()
                return START_STICKY
            }
        }

        if (intent == null) {
            // The system restarted us (START_STICKY) after reclaiming the
            // process. Pick up whatever was left unfinished rather than stop
            // again — the whole point of the sticky restart is that a background
            // kill does not silently halt the queue.
            resumeUnfinishedFromDb()
            return START_STICKY
        }

        val bookId = intent.getIntExtra(EXTRA_BOOK_ID, -1) ?: -1
        if (bookId == -1) {
            stopIfIdle()
            return START_NOT_STICKY
        }

        val force = intent.getBooleanExtra(EXTRA_FORCE, false)
        // A cancelled service can be started again by a new request; clear the
        // latch so the new run is allowed to report progress. The current-book
        // and pending checks must share the worker/resume lock, or a request can
        // enqueue the book in the gap between those two transitions.
        stopping = false
        synchronized(queueLock) {
            val alreadyCurrent = bookId == currentBookId
            if (!alreadyCurrent && force) forced.add(bookId)
            cancelled.remove(bookId)
            if (!alreadyCurrent && pending.add(bookId)) {
                queue.trySend(bookId)
            }
        }
        acquireWakeLock()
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
        // Belt and braces: if anything slipped through between the last
        // stopForeground and here, this is the last chance to clear it.
        runCatching { NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID) }
        super.onDestroy()
    }

    /**
     * One consumer, forever: it takes the next book off the queue, analyses it,
     * and only then looks for another. Restarted after a cancellation so the
     * queue keeps working once the user has stopped the book they didn't want.
     */
    private fun startWorker() {
        worker = scope.launch {
            for (bookId in queue) {
                // Claim the queue item, current-book slot, and analysis job as
                // one transition. Resume can run concurrently with this loop;
                // removing pending before publishing currentBookId used to let
                // that race enqueue the same book a second time.
                val skipped = synchronized(queueLock) {
                    pending.remove(bookId)
                    if (cancelled.remove(bookId)) {
                        true
                    } else {
                        currentBookId = bookId
                        // Create the job while holding the same lock that
                        // cancellation uses, so it cannot observe a current
                        // book with a not-yet-assigned job.
                        analysisJob = launch {
                            runCatching {
                                analyzer.analyze(bookId, force = forced.remove(bookId))
                            }
                        }
                        false
                    }
                }
                if (skipped) {
                    // Stopped while it was waiting; mark the row so the resume
                    // list skips it, then move on to the next book.
                    database.analysisDao.markCancelled(bookId, System.currentTimeMillis())
                    stopIfIdle()
                    continue
                }

                logI(TAG, "Analysing book [$bookId].")
                // join rather than fire-and-forget keeps books strictly one at
                // a time while ACTION_CANCEL can cancel this child job.
                analysisJob?.join()

                synchronized(queueLock) {
                    analysisJob = null
                    currentBookId = null
                }
                stopIfIdle()
            }
        }
    }

    /**
     * Queue everything the pipeline has not finished, skipping books the queue
     * already holds or the worker is analysing. Safe to call while the service
     * is alive — it just re-arms whatever is missing.
     */
    private fun resumeUnfinishedFromDb() {
        acquireWakeLock()
        scope.launch {
            database.analysisDao.getUnfinishedAnalyses().forEach {
                synchronized(queueLock) {
                    if (it.bookId != currentBookId && pending.add(it.bookId)) {
                        queue.trySend(it.bookId)
                    }
                }
            }
            stopIfIdle()
        }
    }

    private fun stopIfIdle() {
        if (currentBookId != null) return
        if (!queue.isEmpty) return
        mascotToken?.let {
            mascotStatus.cancel(it)
            mascotToken = null
        }
        stopping = true
        _active.value = null
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundWith(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /**
     * Acquire a partial wake lock to keep CPU running during analysis.
     * Must be paired with [releaseWakeLock].
     */
    private fun acquireWakeLock() {
        if (wakeLock == null) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NovelAnalysisService::WakeLock")
            wakeLock?.acquire()
        }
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

    /**
     * The compact progress indicator, in the shade rather than in the app.
     *
     * Deliberately a quiet, low-importance notification with no sound: analysis
     * is something the user started implicitly by importing a book, so it should
     * be findable, not intrusive. It goes away by itself when the queue empties.
     */
    private fun notifyProgress(progress: AnalysisProgress) {
        when (progress.status) {
            // A failure is worth a dismissible notification; a cancellation is
            // the user having just asked for this to go away, so it gets none.
            AnalysisStatus.FAILED -> notify(failureNotification(progress))
            AnalysisStatus.CANCELLED -> Unit
            AnalysisStatus.DONE ->
                if (settingsManager.notifyAnalysisComplete.lastValue) notify(progressNotification(progress))
            else -> notify(progressNotification(progress))
        }
    }

    private fun notify(notification: android.app.Notification) {
        if (stopping) return
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun progressNotification(progress: AnalysisProgress): android.app.Notification {
        val stageName = getString(stageLabel(progress))
        val detail = if (progress.totalItems > 0) {
            getString(
                R.string.analysis_notification_detail,
                stageName,
                progress.completedItems,
                progress.totalItems
            )
        } else {
            stageName
        }

        return baseNotification()
            .setContentTitle(
                getString(R.string.analysis_notification_title, progress.bookTitle)
            )
            .setContentText(detail)
            // Always determinate: percent is pipeline-wide, so it is meaningful
            // even while the current stage has no item total (e.g. character
            // extraction's "Reading dialogue" phase). Flipping to an
            // indeterminate bar for every totalItems == 0 stage made the shade
            // look like analysis had stalled the moment it entered one.
            .setProgress(100, progress.percent, false)
            .setOngoing(true)
            .addAction(0, getString(R.string.cancel), cancelIntent(progress.bookId))
            .build()
    }

    private fun failureNotification(progress: AnalysisProgress): android.app.Notification =
        baseNotification()
            .setContentTitle(getString(R.string.analysis_failed_title, progress.bookTitle))
            .setContentText(progress.error ?: getString(R.string.analysis_failed_title, ""))
            .setOngoing(false)
            .setAutoCancel(true)
            .build()

    private fun idleNotification(): android.app.Notification =
        baseNotification()
            .setContentTitle(getString(R.string.analysis_notification_starting))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .build()

    private fun baseNotification(): NotificationCompat.Builder =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

    private fun cancelIntent(bookId: Int): PendingIntent = PendingIntent.getService(
        this,
        bookId,
        Intent(this, NovelAnalysisService::class.java)
            .setAction(ACTION_CANCEL)
            .putExtra(EXTRA_BOOK_ID, bookId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.analysis_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            )
        )
    }

    companion object {
        private const val TAG = "NovelAnalysisService"
        private const val CHANNEL_ID = "novel_analysis"
        // Distinct from ModelDownloadService (4021) and NarrationService (4022).
        // Notification ids are per-app, so a collision here means analysis and
        // narration overwrite each other's notification — and whichever service
        // stops last takes the survivor down with it.
        private const val NOTIFICATION_ID = 4023
        private const val EXTRA_BOOK_ID = "book_id"
        private const val EXTRA_FORCE = "force"
        private const val ACTION_CANCEL = "com.skald.action.CANCEL_ANALYSIS"
        private const val ACTION_RESUME_ALL = "com.skald.action.RESUME_ANALYSIS"

        private val forced: MutableSet<Int> = ConcurrentHashMap.newKeySet()

        private val _active = MutableStateFlow<AnalysisProgress?>(null)

        /** What the service is working on, for any screen that wants to show it. */
        val active = _active.asStateFlow()

        fun analyze(context: Context, bookId: Int, force: Boolean = false) {
            requestBatteryExemption(context)
            val intent = Intent(context, NovelAnalysisService::class.java)
                .putExtra(EXTRA_BOOK_ID, bookId)
                .putExtra(EXTRA_FORCE, force)
            runCatching { context.startForegroundService(intent) }
        }

        /** Asked at most once per process, and only while it would still matter. */
        private var exemptionAsked = false

        /**
         * Ask to be left out of battery optimisation, once.
         *
         * A foreground service holding a partial wake lock is supposed to be
         * enough, and on stock Android it is. It is not enough on the OEM skins
         * that freeze background processes on screen-off regardless — the
         * symptom is analysis that visibly stops the moment the phone is
         * locked and resumes when it is unlocked. Nothing in the app can
         * out-argue that; the exemption is the only switch that turns it off.
         *
         * Asked here rather than at startup because this is the first moment
         * the answer has any consequence, and a permission dialog with no
         * visible reason behind it is one people decline.
         */
        private fun requestBatteryExemption(context: Context) {
            if (exemptionAsked) return
            exemptionAsked = true
            val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (power.isIgnoringBatteryOptimizations(context.packageName)) return
            runCatching {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        .setData(android.net.Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }

        /** Picks up every book left unfinished by a previous process. */
        fun resumeAll(context: Context) {
            val intent = Intent(context, NovelAnalysisService::class.java)
                .setAction(ACTION_RESUME_ALL)
            runCatching { context.startForegroundService(intent) }
        }

        /** Stop one book's analysis, leaving every other book in the queue alone. */
        fun cancel(context: Context, bookId: Int) {
            val intent = Intent(context, NovelAnalysisService::class.java)
                .setAction(ACTION_CANCEL)
                .putExtra(EXTRA_BOOK_ID, bookId)
            runCatching { context.startService(intent) }
        }

        fun stageLabel(progress: AnalysisProgress): Int = when (progress.stage) {
            com.skald.domain.model.analysis.AnalysisStage.IMPORT -> R.string.analysis_stage_import
            com.skald.domain.model.analysis.AnalysisStage.METADATA_LOOKUP ->
                R.string.analysis_stage_metadata
            com.skald.domain.model.analysis.AnalysisStage.TEXT_EXTRACTION ->
                R.string.analysis_stage_text
            com.skald.domain.model.analysis.AnalysisStage.CHAPTER_DETECTION ->
                R.string.analysis_stage_chapters
            com.skald.domain.model.analysis.AnalysisStage.CHARACTER_EXTRACTION ->
                R.string.analysis_stage_characters
            com.skald.domain.model.analysis.AnalysisStage.ENTITY_EXTRACTION ->
                R.string.analysis_stage_entities
            com.skald.domain.model.analysis.AnalysisStage.RELATIONSHIP_EXTRACTION ->
                R.string.analysis_stage_relationships
            com.skald.domain.model.analysis.AnalysisStage.EMBEDDING -> R.string.analysis_stage_embedding
            com.skald.domain.model.analysis.AnalysisStage.IMAGE_DISCOVERY ->
                R.string.analysis_stage_images
            com.skald.domain.model.analysis.AnalysisStage.COMPLETE -> R.string.analysis_stage_complete
        }
    }
}
