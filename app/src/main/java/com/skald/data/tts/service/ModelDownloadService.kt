/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.skald.R
import com.skald.data.tts.TtsEngineProvider
import com.skald.data.tts.TtsInstallState
import com.skald.data.tts.TtsModelInstaller
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsModel
import com.skald.presentation.mascot.MascotOperation
import com.skald.presentation.mascot.MascotStatusController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Downloads a voice model in the foreground so a 150 MB fetch is not killed the
 * moment the user leaves the app, and shows its progress in the shade.
 *
 * Progress is mirrored into [state] so the settings screen can render the same
 * information inline while it happens to be open. The service is the owner; the
 * UI is only an observer, which is why navigating away cannot cancel a download.
 */
@AndroidEntryPoint
class ModelDownloadService : Service() {

    @Inject
    lateinit var installer: TtsModelInstaller

    @Inject
    lateinit var engines: TtsEngineProvider

    @Inject
    lateinit var analyzers: com.skald.data.tts.CharacterAnalyzerProvider

    @Inject
    lateinit var embeddings: com.skald.data.analysis.EmbeddingEngineProvider

    @Inject
    lateinit var analysisRepository: com.skald.domain.repository.AnalysisRepository

    @Inject
    lateinit var preferences: com.skald.data.tts.TtsPreferences

    @Inject
    lateinit var mascotStatus: MascotStatusController

    private var mascotToken: Long? = null

    private val scope = CoroutineScope(SupervisorJob())
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    /**
     * Whether the current network is unmetered (Wi-Fi, ethernet). Checked
     * synchronously against the live [android.net.NetworkCapabilities] rather
     * than trusting `ConnectivityManager.isActiveNetworkMetered`'s "unknown"
     * case, so a device with no network at all is treated as metered — refusing
     * to start is the safe failure there, not silently trying anyway.
     */
    private fun isOnUnmeteredNetwork(): Boolean {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /**
     * The Wi-Fi-only preference guards every download this service starts.
     * Checked inside the download coroutine rather than onStartCommand: the
     * DataStore read is disk I/O and used to runBlocking the main thread on
     * every start delivery. Returns true when the download must be refused,
     * so callers can bail before doing any work.
     */
    private suspend fun refusedOnMeteredNetwork(): Boolean {
        val wifiOnly = runCatching { preferences.wifiOnlyDownloads.first() }.getOrDefault(false)
        val refused = wifiOnly && !isOnUnmeteredNetwork()
        if (refused) {
            android.util.Log.i("SkaldDownload", "Refusing download: Wi-Fi-only is on and no unmetered network is active.")
        }
        return refused
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every start via startForegroundService() must reach startForeground()
        // within seconds or the system kills the process, and several paths
        // below return without ever starting a download (cancel, a bad engine
        // id, a null restart intent). Post a placeholder first on all of them;
        // the branches that do download replace it with their own content. With
        // a download already running the service is foreground, and re-posting
        // would only blank its progress.
        if (job?.isActive != true) {
            startForegroundWith(
                modelNotification(getString(R.string.tts_download_channel), true, 0)
            )
        }
        when (intent?.action) {
            ACTION_CANCEL -> {
                job?.cancel()
                // The dying collector never reaches its terminal update, so any
                // progress snapshot would sit frozen at "Downloading" forever;
                // dropping them here unfreezes the observing screens instantly.
                _state.value = null
                _deepScanState.value = null
                _searchModelState.value = null
                mascotToken?.let { mascotStatus.cancel(it); mascotToken = null }
                finish()
                return START_NOT_STICKY
            }
        }

        if (intent?.action == ACTION_DEEP_SCAN_MODEL) {
            if (job?.isActive == true) return START_STICKY
            // A model added from the Hub carries its own url/filename, because the
            // service has no catalog to look an arbitrary id up in. Built-in ones
            // still resolve by id, so nothing about that path changes.
            val customUrl = intent.getStringExtra(EXTRA_MODEL_URL)
            val builtIn = intent.getStringExtra(EXTRA_MODEL_ID)
                ?.let { com.skald.data.tts.DeepScanModel.fromId(it) }
                ?: analyzers.selectedModel

            val displayName = intent.getStringExtra(EXTRA_MODEL_NAME) ?: builtIn.displayName
            val url = customUrl ?: builtIn.url
            val target = intent.getStringExtra(EXTRA_MODEL_FILE)
                ?.let { java.io.File(java.io.File(filesDir, "models"), it) }
                ?: analyzers.modelFileFor(builtIn)
            val bytes = intent.getLongExtra(EXTRA_MODEL_BYTES, 0L)
                .takeIf { it > 0L } ?: builtIn.bytes
            // Which model this run is actually fetching, so a Characters
            // download and a Questions download — often two different files —
            // can be told apart downstream instead of both lighting up
            // whichever job card merely happens to be watching this flow.
            val modelId = intent.getStringExtra(EXTRA_MODEL_ID) ?: builtIn.id

            startForegroundWith(deepScanNotification(displayName, indeterminate = true, percent = 0))
            mascotToken = mascotStatus.begin(MascotOperation.MODEL_DOWNLOAD)
            job = scope.launch {
                if (refusedOnMeteredNetwork()) {
                    mascotToken?.let { mascotStatus.cancel(it); mascotToken = null }
                    finish()
                    return@launch
                }
                // Any exception that escapes a download coroutine crashes the whole
                // process, so every install is collected inside a guard that turns
                // an unexpected failure into the same visible Failed state.
                try {
                    installer.installFile(
                        url,
                        target,
                        bytes
                    ).collect { install ->
                        _deepScanState.value = modelId to install
                        when (install) {
                            is TtsInstallState.Downloading -> notify(
                                deepScanNotification(displayName, false, (install.fraction * 100).toInt())
                            )
                            is TtsInstallState.Installed -> {
                                mascotToken?.let { mascotStatus.success(it); mascotToken = null }
                                finish()
                            }
                            is TtsInstallState.Failed -> {
                                // Surface the failure instead of vanishing silently.
                                android.util.Log.e("SkaldDeepScan", "download failed", install.cause)
                                notifyFailure(displayName)
                                mascotToken?.let { mascotStatus.error(it); mascotToken = null }
                                finish()
                            }
                            else -> Unit
                        }
                    }
                } catch (throwable: Throwable) {
                    if (throwable is kotlinx.coroutines.CancellationException) throw throwable
                    android.util.Log.e("SkaldDeepScan", "download crashed", throwable)
                    _deepScanState.value = modelId to TtsInstallState.Failed(throwable)
                    notifyFailure(displayName)
                    mascotToken?.let { mascotStatus.error(it); mascotToken = null }
                    finish()
                }
            }
            return START_STICKY
        }

        // The semantic search model rides the same download plumbing: one
        // foreground service, one notification style, one cancel action.
        if (intent?.action == ACTION_SEARCH_MODEL) {
            if (job?.isActive == true) return START_STICKY
            startForegroundWith(
                modelNotification(getString(R.string.novel_search_semantic_model), true, 0)
            )
            mascotToken = mascotStatus.begin(MascotOperation.MODEL_DOWNLOAD)
            job = scope.launch {
                if (refusedOnMeteredNetwork()) {
                    mascotToken?.let { mascotStatus.cancel(it); mascotToken = null }
                    finish()
                    return@launch
                }
                try {
installer.installFile(
                    // The selected embedder, not a hardcoded one — the picker
                    // offers more than a single model now.
                    embeddings.selectedModel.url
                        ?: com.skald.data.embeddings.LlamaEmbeddingEngine.MODEL_URL,
                    embeddings.modelFile,
                    embeddings.selectedModel.bytes.takeIf { it > 0 }
                        ?: com.skald.data.embeddings.LlamaEmbeddingEngine.MODEL_BYTES
                ).collect { install ->
                        _searchModelState.value = install
                        when (install) {
                            is TtsInstallState.Downloading -> notify(
                                modelNotification(
                                    getString(R.string.novel_search_semantic_model),
                                    false,
                                    (install.fraction * 100).toInt()
                                )
                            )

                            is TtsInstallState.Installed -> {
                                // Books indexed while only the hashing fallback
                                // existed keep those vectors under the fallback's
                                // id forever unless the stage is re-armed, so the
                                // new model would never be used on them.
                                embeddings.release()
                                runCatching { analysisRepository.invalidateEmbeddings() }
                                    .onFailure { android.util.Log.e("SkaldSearchModel", "re-index failed", it) }
                                mascotToken?.let { mascotStatus.success(it); mascotToken = null }
                                finish()
                            }
                            is TtsInstallState.Failed -> {
                                android.util.Log.e("SkaldSearchModel", "download failed", install.cause)
                                notifyFailure(getString(R.string.novel_search_semantic_model))
                                mascotToken?.let { mascotStatus.error(it); mascotToken = null }
                                finish()
                            }

                            else -> Unit
                        }
                    }
                } catch (throwable: Throwable) {
                    if (throwable is kotlinx.coroutines.CancellationException) throw throwable
                    android.util.Log.e("SkaldSearchModel", "download crashed", throwable)
                    _searchModelState.value = TtsInstallState.Failed(throwable)
                    notifyFailure(getString(R.string.novel_search_semantic_model))
                    mascotToken?.let { mascotStatus.error(it); mascotToken = null }
                    finish()
                }
            }
            return START_STICKY
        }

        val engineId = intent?.getStringExtra(EXTRA_ENGINE_ID)
            ?.let { runCatching { TtsEngineId.valueOf(it) }.getOrNull() }
            ?: return START_NOT_STICKY.also { finish() }

        // A second request while one is running is ignored rather than queued:
        // two concurrent 150 MB downloads on a phone help nobody.
        if (job?.isActive == true) return START_STICKY

        val model = engines.engine(engineId).model
        startForegroundWith(notification(model, indeterminate = true, percent = 0))

        mascotToken = mascotStatus.begin(MascotOperation.MODEL_DOWNLOAD)
        job = scope.launch {
            if (refusedOnMeteredNetwork()) {
                mascotToken?.let { mascotStatus.cancel(it); mascotToken = null }
                finish()
                return@launch
            }
            installer.install(model).collect { install ->
                _state.value = TtsDownloadState(engineId, install)
                when (install) {
                    is TtsInstallState.Downloading -> notify(
                        notification(
                            model,
                            indeterminate = false,
                            percent = (install.fraction * 100).toInt()
                        )
                    )

                    is TtsInstallState.Extracting -> notify(
                        notification(model, indeterminate = true, percent = 0, extracting = true)
                    )

                    is TtsInstallState.Installed -> {
                        mascotToken?.let { mascotStatus.success(it); mascotToken = null }
                        finish()
                    }
                    is TtsInstallState.Failed -> {
                        mascotToken?.let { mascotStatus.error(it); mascotToken = null }
                        finish()
                    }
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        mascotToken?.let { mascotStatus.cancel(it); mascotToken = null }
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundWith(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notify(notification: android.app.Notification) {
        // Posting is best-effort: on Android 13+ the user may have refused the
        // notification permission, and the download should continue regardless.
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun notification(
        model: TtsModel,
        indeterminate: Boolean,
        percent: Int,
        extracting: Boolean = false
    ): android.app.Notification {
        val cancel = PendingIntent.getService(
            this,
            0,
            Intent(this, ModelDownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val status = when {
            extracting -> getString(R.string.tts_download_extracting)
            indeterminate -> getString(R.string.tts_download_starting)
            else -> getString(R.string.tts_download_progress, percent)
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(model.displayName)
            .setContentText(status)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .addAction(0, getString(R.string.cancel), cancel)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun deepScanNotification(title: String, indeterminate: Boolean, percent: Int) =
        modelNotification(title, indeterminate, percent)

    private fun modelNotification(
        title: String,
        indeterminate: Boolean,
        percent: Int
    ): android.app.Notification {
        val cancel = PendingIntent.getService(
            this, 1,
            Intent(this, ModelDownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val status = if (indeterminate) getString(R.string.tts_download_starting)
        else getString(R.string.tts_download_progress, percent)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(status)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .addAction(0, getString(R.string.cancel), cancel)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun notifyFailure(title: String) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(getString(R.string.tts_download_failed))
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setAutoCancel(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(this).notify(FAILURE_NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.tts_download_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        NotificationManagerCompat.from(this).createNotificationChannel(channel)
    }

    private fun finish() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Snapshot of the running download, or null when idle. */
    data class TtsDownloadState(val engineId: TtsEngineId, val install: TtsInstallState)

    companion object {
        private const val CHANNEL_ID = "tts_model_download"
        private const val NOTIFICATION_ID = 4021
        // Not NOTIFICATION_ID + 1: that is 4022, which NarrationService owns.
        private const val FAILURE_NOTIFICATION_ID = 4033
        private const val ACTION_CANCEL = "com.skald.action.CANCEL_TTS_DOWNLOAD"
        private const val EXTRA_ENGINE_ID = "engine_id"
        private const val EXTRA_MODEL_ID = "model_id"
        private const val EXTRA_MODEL_NAME = "model_name"
        private const val EXTRA_MODEL_URL = "model_url"
        private const val EXTRA_MODEL_FILE = "model_file"
        private const val EXTRA_MODEL_BYTES = "model_bytes"
        const val ACTION_DEEP_SCAN_MODEL = "com.skald.action.DOWNLOAD_DEEP_SCAN_MODEL"
        const val ACTION_SEARCH_MODEL = "com.skald.action.DOWNLOAD_SEARCH_MODEL"

        private val _state = MutableStateFlow<TtsDownloadState?>(null)

        /** Observed by settings to show progress inline. */
        val state = _state.asStateFlow()

        /**
         * Which model is downloading and how far it has got — id first,
         * because Characters and Questions can point at two different models
         * and a settings card must never light up for a download it did not
         * ask for.
         */
        private val _deepScanState = MutableStateFlow<Pair<String, TtsInstallState>?>(null)

        /** Progress of a generation-model download, for the settings screen. */
        val deepScanState = _deepScanState.asStateFlow()

        private val _searchModelState = MutableStateFlow<TtsInstallState?>(null)

        /** Progress of the semantic search model download. */
        val searchModelState = _searchModelState.asStateFlow()

        fun start(context: Context, engineId: TtsEngineId) {
            val intent = Intent(context, ModelDownloadService::class.java)
                .putExtra(EXTRA_ENGINE_ID, engineId.name)
            context.startForegroundService(intent)
        }

        /** Download a model added from the Hub, which has no catalog entry. */
        fun downloadModel(context: Context, model: com.skald.data.models.LlmModel) {
            val intent = Intent(context, ModelDownloadService::class.java)
                .setAction(ACTION_DEEP_SCAN_MODEL)
                .putExtra(EXTRA_MODEL_ID, model.id)
                .putExtra(EXTRA_MODEL_NAME, model.displayName)
                .putExtra(EXTRA_MODEL_URL, model.url)
                .putExtra(EXTRA_MODEL_FILE, model.fileName)
                .putExtra(EXTRA_MODEL_BYTES, model.bytes)
            context.startForegroundService(intent)
        }

        fun downloadDeepScanModel(context: Context, modelId: String) {
            val intent = Intent(context, ModelDownloadService::class.java)
                .setAction(ACTION_DEEP_SCAN_MODEL)
                .putExtra(EXTRA_MODEL_ID, modelId)
            context.startForegroundService(intent)
        }

        fun downloadSearchModel(context: Context) {
            val intent = Intent(context, ModelDownloadService::class.java)
                .setAction(ACTION_SEARCH_MODEL)
            context.startForegroundService(intent)
        }

        fun cancel(context: Context) {
            val intent = Intent(context, ModelDownloadService::class.java)
                .setAction(ACTION_CANCEL)
            context.startService(intent)
        }
    }
}
