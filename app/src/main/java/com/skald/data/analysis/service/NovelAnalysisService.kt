/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis.service

import com.skald.core.helpers.suspendRunCatching
import com.skald.data.service.ForegroundServiceStarter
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
import android.os.SystemClock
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
import com.skald.presentation.main.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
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
 *
 * Screen-off/background survival: a PARTIAL_WAKE_LOCK is held from the first
 * queued book until the queue drains, and every stop path
 * ([AnalysisServiceStopGuard]) requires an empty queue with nothing in flight,
 * so analysis cannot be ended by our own bookkeeping mid-work. Residual kills
 * on Huawei/EMUI devices are OEM freezing of apps under automatic launch
 * management; the requested battery-optimization exemption is the app-side
 * mitigation, and the user-level switch is Settings → Battery → App launch →
 * manage manually.
 *
 * Verified against a mid-run stop captured on EMUI (repro log, 02:49:16):
 * an "AppBgModeMgr … serviceType:1 stop" record alone is not evidence of an
 * OEM kill. That one was this class's own path — a delivered ACTION_CANCEL
 * cancelled the only book, the queue drained, and [stopIfIdle] tore the
 * service down; PassThroughStats merely measured our startForeground→stop
 * interval (fg_duration). Distinguishing signatures: an app-initiated stop
 * carries NotificationService "reason = 8" (APP_CANCEL) plus a
 * NotificationManager.cancel logged from our own pid, and any restart lands
 * in the same process; an EMUI freeze/kill surfaces as AwareProcess/lmkd or
 * "Force stopping" records and ends the process itself.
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

    /** Limits NotificationManager Binder traffic without slowing live UI progress. */
    private val notificationThrottle = AnalysisNotificationThrottle()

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
    private val stopGuard = AnalysisServiceStopGuard()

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
        synchronized(queueLock) {
            stopGuard.startCommandBegan(startId)
            stopping = false
        }
        startForegroundWith(idleNotification())
        val result = try {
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
                    }
                }
                START_NOT_STICKY
            }

            ACTION_RESUME_ALL -> {
                resumeUnfinishedFromDb()
                START_STICKY
            }

            null -> {
                // Only the system restarts us (START_STICKY) with a null intent.
                // Pick up whatever was left unfinished rather than stop
                // again — the whole point of the sticky restart is that a background
                // kill does not silently halt the queue. Every in-app sender sets an
                // explicit action, so action == null can only mean restart here;
                // dispatching on intent?.action must never treat an actionless
                // request as a restart (that stranded every fresh analysis).
                resumeUnfinishedFromDb()
                START_STICKY
            }

            ACTION_ANALYZE -> {
                val bookId = intent.getIntExtra(EXTRA_BOOK_ID, -1)
                if (bookId == -1) {
                    START_NOT_STICKY
                } else {
                    val force = intent.getBooleanExtra(EXTRA_FORCE, false)
                    // The current-book and pending checks share the worker/resume
                    // lock, so a request cannot enqueue the same book in a handoff.
                    synchronized(queueLock) {
                        val alreadyCurrent = bookId == currentBookId
                        if (!alreadyCurrent && force) forced.add(bookId)
                        cancelled.remove(bookId)
                        if (!alreadyCurrent && pending.add(bookId)) {
                            queue.trySend(bookId)
                        }
                    }
                    acquireWakeLock()
                    START_STICKY
                }
            }

            else -> START_NOT_STICKY
            }
        } finally {
            synchronized(queueLock) {
                stopGuard.startCommandFinished()
            }
        }

        stopIfIdle()
        return result
    }

    override fun onDestroy() {
        stopping = true
        notificationThrottle.reset()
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
                            try {
                                analyzer.analyze(bookId, force = forced.remove(bookId))
                            } catch (cancellation: CancellationException) {
                                // Never swallow cancellation: rethrow so this job
                                // actually ends cancelled rather than masquerading
                                // as a finished analysis.
                                throw cancellation
                            } catch (failure: Throwable) {
                                // Failures are surfaced through the analyzer's own
                                // progress flow; nothing to do here.
                                logI(TAG, "Analysis of book [$bookId] crashed: $failure")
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
                announceClaimed(bookId)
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
        synchronized(queueLock) {
            stopGuard.resumeBegan()
        }
        scope.launch {
            try {
                database.analysisDao.getUnfinishedAnalyses().forEach {
                    synchronized(queueLock) {
                        if (it.bookId != currentBookId && pending.add(it.bookId)) {
                            queue.trySend(it.bookId)
                        }
                    }
                }
            } finally {
                synchronized(queueLock) {
                    stopGuard.resumeFinished()
                }
                stopIfIdle()
            }
        }
    }

    private fun stopIfIdle() {
        if (stopping) return
        var tokenToCancel: Long? = null
        val finalized = synchronized(queueLock) {
            val candidateStartId = stopGuard.stopCandidate(
                hasCurrentBook = currentBookId != null,
                hasPendingBooks = pending.isNotEmpty()
            ) ?: return@synchronized false

            // Keep this framework side effect in the same critical section as
            // the queue decision. onStartCommand takes queueLock before publishing
            // a newer start, so work cannot appear after a successful stop request
            // but before foreground/wake-lock teardown.
            if (!stopSelfResult(candidateStartId) || !stopGuard.canFinalizeStop(
                    candidateStartId = candidateStartId,
                    hasCurrentBook = currentBookId != null,
                    hasPendingBooks = pending.isNotEmpty()
                )
            ) {
                false
            } else {
                tokenToCancel = mascotToken
                mascotToken = null
                stopping = true
                notificationThrottle.reset()
                _active.value = null
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                true
            }
        }
        if (finalized) tokenToCancel?.let { mascotStatus.cancel(it) }
    }

    /**
     * Posts a book-specific RUNNING notification the moment the worker claims
     * a book, before the analyzer's first event. Whole-file pipeline stages
     * (text extraction, metadata lookup) can stay silent for minutes, and the
     * generic "Preparing analysis" card sitting there the whole time reads as
     * a hang. Runs on the worker dispatcher; a missing title (deleted book)
     * falls back to a generic line.
     */
    private suspend fun announceClaimed(bookId: Int) {
        if (stopping) return
        val title = suspendRunCatching {
            database.bookDao.findBookById(bookId)?.title
        }.getOrNull().orEmpty()
        val placeholder = AnalysisProgress(
            bookId = bookId,
            bookTitle = title,
            stage = com.skald.domain.model.analysis.AnalysisStage.IMPORT,
            status = AnalysisStatus.RUNNING,
            updatedAt = System.currentTimeMillis()
        )
        _active.value = placeholder
        notifyProgressImmediately(placeholder)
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
        if (progress.status == AnalysisStatus.CANCELLED) {
            notificationThrottle.reset()
            return
        }

        when (val decision = notificationThrottle.offer(progress, SystemClock.elapsedRealtime())) {
            AnalysisNotificationThrottle.Decision.Immediate -> notifyProgressImmediately(progress)
            is AnalysisNotificationThrottle.Decision.Schedule -> scope.launch {
                delay(decision.delayMillis)
                notificationThrottle.consumeScheduled(
                    decision.token,
                    SystemClock.elapsedRealtime()
                )?.let {
                    notifyProgressImmediately(it)
                }
            }
            AnalysisNotificationThrottle.Decision.Ignore -> Unit
        }
    }

    private fun notifyProgressImmediately(progress: AnalysisProgress) {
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

        return baseNotification(progress.bookId)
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
        baseNotification(progress.bookId)
            .setContentTitle(getString(R.string.analysis_failed_title, progress.bookTitle))
            .setContentText(progress.error ?: getString(R.string.analysis_failed_title, ""))
            .setOngoing(false)
            .setAutoCancel(true)
            .build()

    private fun idleNotification(): android.app.Notification =
        baseNotification(bookId = null)
            .setContentTitle(getString(R.string.analysis_notification_starting))
            // Determinate-at-zero, NOT indeterminate: the first real progress
            // event can lag minutes behind on huge books (whole-file PDF text
            // extraction emits nothing until done), and an indeterminate bar
            // in that window reads as an infinite hang. A parked 0% bar with
            // the tap-through intent reads as "working".
            .setProgress(100, 0, false)
            .setOngoing(true)
            .build()

    private fun baseNotification(bookId: Int?): NotificationCompat.Builder =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            // Tapping the shade entry must land on the book it is about,
            // not just the app's default tab — without this the notification
            // is a "come find it yourself" decoration.
            .setContentIntent(openAppPendingIntent(bookId))

    private fun openAppPendingIntent(bookId: Int?): PendingIntent {
        val launch = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .apply {
                if (bookId != null) {
                    action = ACTION_OPEN_ANALYSIS
                    putExtra(EXTRA_BOOK_ID, bookId)
                }
            }
        return PendingIntent.getActivity(
            this,
            // Distinct per book so a tap on book A's notification cannot be
            // satisfied by book B's stale PendingIntent extras.
            /* requestCode = */ bookId ?: 0,
            launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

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
        // Not private: MainActivity reads this off the intent a notification
        // tap delivers, to know which book's info screen to open.
        const val EXTRA_BOOK_ID = "book_id"
        private const val EXTRA_FORCE = "force"
        private const val ACTION_ANALYZE = "com.skald.action.ANALYZE_BOOK"
        private const val ACTION_CANCEL = "com.skald.action.CANCEL_ANALYSIS"
        private const val ACTION_RESUME_ALL = "com.skald.action.RESUME_ANALYSIS"
        /** Set on the notification's tap intent; routes MainActivity to the book being analysed. */
        const val ACTION_OPEN_ANALYSIS = "com.skald.action.OPEN_ANALYSIS"

        private val forced: MutableSet<Int> = ConcurrentHashMap.newKeySet()

        private val _active = MutableStateFlow<AnalysisProgress?>(null)

        /** What the service is working on, for any screen that wants to show it. */
        val active = _active.asStateFlow()

        fun analyze(context: Context, bookId: Int, force: Boolean = false) {
            requestBatteryExemption(context)
            // The action is load-bearing: onStartCommand dispatches on
            // intent?.action, and an actionless intent would be mistaken for a
            // START_STICKY restart and resume from an empty DB instead of queueing.
            val intent = Intent(context, NovelAnalysisService::class.java)
                .setAction(ACTION_ANALYZE)
                .putExtra(EXTRA_BOOK_ID, bookId)
                .putExtra(EXTRA_FORCE, force)
            ForegroundServiceStarter.start(context, intent)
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
            // The standard exemption is what stock Android and most OEMs
            // honor. The vendor skins named in OEM_AUTOSTART_SCREENS ignore
            // it outright and freeze the process on screen-off regardless —
            // for those, the only real switch is their own autostart/"protected
            // apps" list, which has no standard API and must be opened directly.
            if (openOemAutostartSettings(context)) return
            runCatching {
                context.startActivity(
                    Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        .setData(android.net.Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }

        /**
         * Known component names of the "autostart"/"protected apps" screens
         * that MIUI, EMUI/Magic UI, ColorOS, and FuntouchOS/OriginOS ship
         * instead of respecting [PowerManager.isIgnoringBatteryOptimizations].
         * Tried in order; only the one matching the device's actual skin
         * resolves; a stock or unrecognised device resolves none and falls
         * through to the standard exemption dialog.
         */
        private val OEM_AUTOSTART_SCREENS = listOf(
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
            "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.letv.android.letvsafe" to "com.letv.android.letvsafe.AutobootManageActivity"
        )

        private fun openOemAutostartSettings(context: Context): Boolean {
            for ((pkg, cls) in OEM_AUTOSTART_SCREENS) {
                val intent = Intent().apply {
                    component = android.content.ComponentName(pkg, cls)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (context.packageManager.resolveActivity(intent, 0) == null) continue
                if (runCatching { context.startActivity(intent) }.isSuccess) return true
            }
            return false
        }

        /** Picks up every book left unfinished by a previous process. */
        fun resumeAll(context: Context) {
            val intent = Intent(context, NovelAnalysisService::class.java)
                .setAction(ACTION_RESUME_ALL)
            ForegroundServiceStarter.start(context, intent)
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
