/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import android.app.Application
import com.skald.domain.tts.TtsModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/** Progress of getting a model onto the device, for a determinate progress bar. */
sealed interface TtsInstallState {
    data class Downloading(val bytesRead: Long, val totalBytes: Long) : TtsInstallState {
        // A server that does not advertise a length (totalBytes == 0) or reports
        // a length smaller than what it actually streams must never produce
        // NaN/Infinity progress — callers feed this into a progress bar and a
        // notification, neither of which tolerates those.
        val fraction: Float
            get() = if (totalBytes > 0) (bytesRead.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }

    /** Extraction has no cheap total, so this reports files rather than a fraction. */
    data class Extracting(val filesWritten: Int) : TtsInstallState
    data class Installed(val modelDir: File) : TtsInstallState
    data class Failed(val cause: Throwable) : TtsInstallState
}

/**
 * Downloads and unpacks voice models into app-private storage.
 *
 * Kept separate from [com.skald.domain.tts.TtsEngine] on purpose: fetching
 * 150 MB is a long, cancellable, resumable, user-visible operation with nothing
 * to do with inference, and every engine needs the same handling.
 */
/** Where a voice model stands on disk. */
sealed interface TtsModelStatus {
    data object NotInstalled : TtsModelStatus
    data class Installed(val modelDir: File) : TtsModelStatus

    /** Files are present but failed to load; only a reinstall fixes it. */
    data class Broken(val cause: Throwable) : TtsModelStatus
}

@Singleton
class TtsModelInstaller @Inject constructor(
    application: Application
) {

    private val ttsDir = File(application.filesDir, "tts")

    fun modelDir(model: TtsModel): File = File(ttsDir, model.installDirName)

    /**
     * Download a single file (e.g. the deep-scan LLM's .task) to [destination],
     * emitting progress. Used for models that are one file rather than an
     * archive, so there is no extraction step.
     */
    fun installFile(url: String, destination: File, expectedBytes: Long): Flow<TtsInstallState> =
        flow {
            if (destination.exists()) {
                emit(TtsInstallState.Installed(destination))
                return@flow
            }
            destination.parentFile?.mkdirs()
            val partial = File(destination.parentFile, destination.name + ".part")
            try {
                requireFreeSpace(destination.parentFile?.usableSpace ?: 0L, expectedBytes)
                download(url, partial, expectedBytes) { read, total ->
                    emit(TtsInstallState.Downloading(read, total))
                }
                if (!partial.renameTo(destination)) {
                    throw IOException("Could not move the download into place at ${destination.path}")
                }
            } catch (failure: Throwable) {
                partial.delete()
                throw failure
            }
            emit(TtsInstallState.Installed(destination))
        }.reportFailures().flowOn(Dispatchers.IO)

    private val broken = MutableStateFlow<Map<String, Throwable>>(emptyMap())

    /**
     * A model counts as installed only once the marker file is written, so a
     * download killed midway is never mistaken for a usable model. A model that
     * failed to load is [TtsModelStatus.Broken] until it is reinstalled.
     */
    fun status(model: TtsModel): TtsModelStatus {
        broken.value[model.installDirName]?.let { return TtsModelStatus.Broken(it) }
        return if (markerFile(model).exists()) {
            TtsModelStatus.Installed(modelDir(model))
        } else {
            TtsModelStatus.NotInstalled
        }
    }

    fun isInstalled(model: TtsModel): Boolean = status(model) is TtsModelStatus.Installed

    /**
     * Records that [model]'s files are on disk but do not load. The marker is
     * deleted so a later process also treats the model as needing a reinstall.
     */
    fun markBroken(model: TtsModel, cause: Throwable) {
        markerFile(model).delete()
        broken.update { it + (model.installDirName to cause) }
    }

    fun uninstall(model: TtsModel): Boolean {
        broken.update { it - model.installDirName }
        return modelDir(model).deleteRecursively()
    }

    /**
     * Fetches and extracts [model], emitting progress. Cancelling the collecting
     * coroutine aborts the install and cleans up the partial directory.
     */
    fun install(model: TtsModel): Flow<TtsInstallState> = flow {
        val destination = modelDir(model)
        if (isInstalled(model)) {
            emit(TtsInstallState.Installed(destination))
            return@flow
        }
        // Any leftovers are from a previous failed attempt and can't be trusted.
        destination.deleteRecursively()
        val archive = File(ttsDir, "${model.installDirName}.tar.bz2")
        try {
            ttsDir.mkdirs()
            requireFreeSpace(ttsDir.usableSpace, requiredInstallBytes(model.downloadBytes, model.totalDownloadBytes))
            // The archive and any extra files (a separate vocoder, say) are
            // reported as one download so the user sees a single progress bar.
            val grandTotal = model.totalDownloadBytes
            var completed = 0L
            download(model.downloadUrl, archive, model.downloadBytes) { read, total ->
                emit(TtsInstallState.Downloading(completed + read, grandTotal))
            }
            completed += model.downloadBytes
            extract(archive, destination) { count ->
                emit(TtsInstallState.Extracting(count))
            }
            for (extra in model.extraFiles) {
                val target = File(destination, extra.fileName)
                val soFar = completed
                download(extra.url, target, extra.sizeBytes) { read, _ ->
                    emit(TtsInstallState.Downloading(soFar + read, grandTotal))
                }
                completed += extra.sizeBytes
            }
            markerFile(model).writeText(model.downloadUrl)
        } catch (failure: Throwable) {
            destination.deleteRecursively()
            throw failure
        } finally {
            archive.delete()
        }
        broken.update { it - model.installDirName }
        emit(TtsInstallState.Installed(destination))
    }.reportFailures().flowOn(Dispatchers.IO)

    private suspend fun download(
        url: String,
        destination: File,
        expectedBytes: Long,
        onProgress: suspend (bytesRead: Long, totalBytes: Long) -> Unit
    ) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
        }

        // HttpURLConnection.read() blocks the IO thread, so the
        // ensureActive() inside the loop cannot interrupt a read that is
        // already in flight. A watcher child cancelled together with us
        // closes the socket under that read — cancel aborts immediately
        // instead of hanging until READ_TIMEOUT_MS. (Stable-API stand-in
        // for Job.invokeOnCompletion(onCancelling = true), which is
        // internal to kotlinx.coroutines.)
        coroutineScope {
            val cancelWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } catch (cancellation: CancellationException) {
                    connection.disconnect()
                    throw cancellation
                }
            }
            try {

                // Reject error responses before reading any body: a gated (401/403)
                // or missing (404) file must surface as a readable failure instead of
                // a cryptic socket error, and never be written to disk as a .gguf.
                val code = connection.responseCode
                if (code !in 200..299) {
                    val reason = when (code) {
                        401, 403 -> "access denied — this model may be gated"
                        else -> "server error"
                    }
                    throw IOException("$reason (HTTP $code) for $url")
                }
                // Releases are served from a CDN and the length is not always
                // advertised; fall back to the published estimate so the progress
                // bar stays determinate.
                val total = connection.contentLengthLong.takeIf { it > 0 } ?: expectedBytes
                connection.inputStream.buffered().use { input ->
                    FileOutputStream(destination).use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var read = 0L
                        var lastReported = 0L

                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            read += count

                            // Emitting per 64 KB read would swamp the UI.
                            if (read - lastReported >= PROGRESS_INTERVAL_BYTES) {
                                lastReported = read
                                onProgress(read, total)
                            }
                        }
                        onProgress(read, total)
                    }
                }
            } finally {
                cancelWatcher.cancel()
            }
        }
    }

    private suspend inline fun extract(
        archive: File,
        destination: File,
        onProgress: (filesWritten: Int) -> Unit
    ) {
        destination.mkdirs()
        val canonicalDestination = destination.canonicalPath
        var written = 0

        TarArchiveInputStream(
            BZip2CompressorInputStream(BufferedInputStream(archive.inputStream()))
        ).use { tar ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = tar.nextEntry ?: break

                // The archive nests everything under a top-level folder that
                // duplicates installDirName; drop it so paths stay predictable.
                val relative = entry.name.substringAfter('/', missingDelimiterValue = "")
                if (relative.isEmpty()) continue

                val target = File(destination, relative)
                // Guard against path traversal in a downloaded archive.
                if (!target.canonicalPath.startsWith(canonicalDestination)) {
                    error("Archive entry escapes destination: ${entry.name}")
                }

                if (entry.isDirectory) {
                    target.mkdirs()
                    continue
                }

                target.parentFile?.mkdirs()
                FileOutputStream(target).use { output -> tar.copyTo(output, BUFFER_SIZE) }
                written++
                onProgress(written)
            }
        }
    }

    private fun markerFile(model: TtsModel) = File(modelDir(model), ".installed")

    internal companion object {
        /** Extracting a .tar.bz2 voice takes about twice the archive size again. */
        private const val EXTRACTION_FACTOR = 2

        /** Archive + its extracted contents + extra files, all on disk at once. */
        fun requiredInstallBytes(archiveBytes: Long, totalDownloadBytes: Long): Long =
            totalDownloadBytes + EXTRACTION_FACTOR * archiveBytes

        /** [usable] is 0 on some filesystems; only fail when it is known to be too small. */
        fun requireFreeSpace(usable: Long, needed: Long) {
            if (needed > 0 && usable in 1 until needed) {
                throw IOException(
                    "Not enough free space (need ${needed / 1_000_000} MB, have ${usable / 1_000_000} MB)"
                )
            }
        }

        /**
         * Turns an upstream failure into [TtsInstallState.Failed]. Uses the
         * catch operator so a collector's own exception is never re-reported as
         * an install failure; a cancellation still stops the flow.
         */
        fun Flow<TtsInstallState>.reportFailures(): Flow<TtsInstallState> = catch { failure ->
            if (failure is CancellationException) throw failure
            emit(TtsInstallState.Failed(failure))
        }

        private const val BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_INTERVAL_BYTES = 512 * 1024L
        private const val CONNECT_TIMEOUT_MS = 30_000
        private const val READ_TIMEOUT_MS = 60_000
    }
}
