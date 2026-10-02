/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis

import android.content.Context
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.text.textembedder.TextEmbedder
import com.skald.core.log.logE
import com.skald.data.compute.Backend
import com.skald.data.compute.ComputeJob
import com.skald.data.compute.ComputeReports
import com.skald.domain.analysis.EmbeddingEngine
import com.skald.domain.analysis.Vectors
import com.skald.data.embeddings.EmbeddingFailedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal enum class MediaPipeBackend { CPU, GPU }

internal enum class MediaPipeLoadAction { KEEP, LOAD_CPU, PROBE_CPU_AND_GPU }

/** Pure policy kept separate from MediaPipe so screen/background cases are unit-testable. */
internal fun mediaPipeLoadAction(
    cached: MediaPipeBackend?,
    allowGpu: Boolean,
    isInteractive: Boolean
): MediaPipeLoadAction = when {
    cached == MediaPipeBackend.CPU -> MediaPipeLoadAction.KEEP
    cached == MediaPipeBackend.GPU && allowGpu && isInteractive -> MediaPipeLoadAction.KEEP
    cached == MediaPipeBackend.GPU -> MediaPipeLoadAction.LOAD_CPU
    allowGpu && isInteractive -> MediaPipeLoadAction.PROBE_CPU_AND_GPU
    else -> MediaPipeLoadAction.LOAD_CPU
}

/**
 * The real semantic engine: a sentence encoder running on-device through
 * MediaPipe — the same runtime the deep character scan already uses, so it adds
 * a task library rather than a second inference stack.
 *
 * The model is a separate ~6 MB download because bundling it would grow the APK
 * for every user including the ones who never search. Until it is downloaded,
 * [EmbeddingEngineProvider] hands out [HashingEmbeddingEngine] instead and the
 * app works, just with lexical rather than semantic matching.
 */
class MediaPipeEmbeddingEngine(
    private val context: Context,
    private val modelFile: File,
    override val id: String,
    override val dimension: Int,
    private val reports: com.skald.data.compute.ComputeReports? = null,
    /** False for foreground-service indexing, which must stay headless-safe. */
    private val allowGpu: Boolean = true
) : EmbeddingEngine {

    override val requiresModel: Boolean = true

    @Volatile
    private var embedder: TextEmbedder? = null

    /** Which backend won the load-time comparison. Null until loaded. */
    @Volatile
    var accelerator: Delegate? = null
        private set

    /**
     * MediaPipe delegates and TextEmbedder are used and destroyed on one thread.
     * This both serializes the non-thread-safe task object and lets a cached GPU
     * delegate be closed before its CPU replacement is invoked.
     */
    private val inferenceThread = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "skald-mediapipe-$id").apply { isDaemon = true }
    }
    private val inference = inferenceThread.asCoroutineDispatcher()
    private val closing = AtomicBoolean(false)

    override suspend fun isReady(): Boolean = modelFile.exists()

    /**
     * Loads on whichever delegate is measurably faster here.
     *
     * MediaPipe will happily accept `Delegate.GPU` on a device where it is the
     * wrong choice. On a shared-memory SoC the GPU path spends its time copying
     * tensors across a boundary that is not physically there — the effect
     * llama.cpp #5965 measured at 13.6x *against* the GPU on Adreno and Mali. So
     * both are built and timed, and CPU keeps the job unless the GPU actually
     * beat it.
     */
    private fun ensureLoaded(): TextEmbedder {
        val interactive = screenIsOn()
        val cached = when (accelerator) {
            Delegate.CPU -> MediaPipeBackend.CPU
            Delegate.GPU -> MediaPipeBackend.GPU
            else -> null
        }
        return when (mediaPipeLoadAction(cached, allowGpu, interactive)) {
            MediaPipeLoadAction.KEEP -> checkNotNull(embedder)
            MediaPipeLoadAction.LOAD_CPU -> {
                // If this was a screen-on GPU, close it on the inference thread
                // before creating or invoking the CPU replacement. Once on CPU,
                // KEEP above deliberately avoids re-probing on every unlock.
                closeLoaded()
                loadCpu(
                    if (!allowGpu) "Background analysis uses the headless CPU path"
                    else "Screen off — switched from the display-linked GPU delegate"
                )
            }
            MediaPipeLoadAction.PROBE_CPU_AND_GPU -> probeInteractive()
        }
    }

    private fun loadCpu(gpuUnavailableReason: String): TextEmbedder {
        val cpu = build(Delegate.CPU)
        val cpuNanos = timeProbe(cpu)
        publish(cpuNanos, Long.MAX_VALUE, gpuUnavailableReason)
        accelerator = Delegate.CPU
        embedder = cpu
        return cpu
    }

    private fun probeInteractive(): TextEmbedder {
        val cpu = build(Delegate.CPU)
        val cpuNanos = timeProbe(cpu)
        val gpu = runCatching { build(Delegate.GPU) }.getOrElse { e ->
            logE(TAG, "GPU delegate unavailable: ${e.message}")
            null
        }
        val gpuNanos = gpu?.let { timeProbe(it) } ?: Long.MAX_VALUE

        val gpuWins = gpuNanos < cpuNanos
        android.util.Log.i(
            TAG,
            "$id probe: cpu %.1fms gpu %s -> %s".format(
                cpuNanos / 1e6,
                if (gpuNanos == Long.MAX_VALUE) "n/a" else "%.1fms".format(gpuNanos / 1e6),
                if (gpuWins) "GPU" else "CPU"
            )
        )

        publish(
            cpuNanos,
            gpuNanos,
            if (gpu == null) "The delegate refused this model" else null
        )

        val loser = if (gpuWins) cpu else gpu
        runCatching { loser?.close() }
        accelerator = if (gpuWins) Delegate.GPU else Delegate.CPU
        return (if (gpuWins) gpu!! else cpu).also { embedder = it }
    }

    private fun publish(cpuNanos: Long, gpuNanos: Long, gpuUnavailableReason: String?) {
        val store = reports ?: return
        val timings = mutableMapOf<Backend, Result<Double>>(
            Backend.CPU to Result.success(cpuNanos / 1e6)
        )
        val unavailable = mutableMapOf(
            // MediaPipe's task API exposes CPU and GPU only; saying "not offered"
            // is honest where "unsupported" would blame the device.
            Backend.NNAPI to "MediaPipe exposes no NNAPI backend"
        )
        if (gpuUnavailableReason != null || gpuNanos == Long.MAX_VALUE) {
            unavailable[Backend.GPU] = gpuUnavailableReason ?: "The delegate refused this model"
        } else {
            timings[Backend.GPU] = Result.success(gpuNanos / 1e6)
        }
        store.publish(
            ComputeReports.from(
                job = ComputeJob.SEARCH,
                engineId = id,
                runtime = "MediaPipe",
                timings = timings,
                unavailable = unavailable
            )
        )
    }

    private fun screenIsOn(): Boolean = runCatching {
        (context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager)
            .isInteractive
    }.getOrDefault(false)

    private fun build(delegate: Delegate): TextEmbedder = TextEmbedder.createFromOptions(
        context,
        TextEmbedder.TextEmbedderOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetPath(modelFile.absolutePath)
                    .setDelegate(delegate)
                    .build()
            )
            // Normalising in the model means the stored vectors are unit
            // length, and similarity is then a plain dot product.
            .setL2Normalize(true)
            .setQuantize(false)
            .build()
    )

    /** One embed on a fixed sentence, warmed up first so lazy init is not counted. */
    private fun timeProbe(candidate: TextEmbedder): Long = runCatching {
        repeat(2) { candidate.embed(PROBE_TEXT) }
        val startedAt = System.nanoTime()
        repeat(PROBE_RUNS) { candidate.embed(PROBE_TEXT) }
        (System.nanoTime() - startedAt) / PROBE_RUNS
    }.getOrElse { e ->
        logE(TAG, "probe failed: ${e.message}")
        Long.MAX_VALUE
    }

    override suspend fun embed(text: String): FloatArray = runCatching {
        withContext(inference) {
            check(!closing.get()) { "MediaPipe engine is closing" }
            val result = ensureLoaded().embed(text)
            val floats = result.embeddingResult().embeddings().firstOrNull()?.floatEmbedding()
                ?: throw EmbeddingFailedException("MediaPipe returned no embedding")
            Vectors.normalise(floats.copyOf())
        }
    }.getOrElse { throwable ->
        // A cancelled caller must stay cancelled: swallowing the exception here
        // used to keep a cancelled stage grinding through its whole batch,
        // writing zero vectors as it went, instead of stopping within one chunk.
        if (throwable is CancellationException) throw throwable
        // Throw rather than return zeros: see EmbeddingFailedException.
        logE(TAG, "Embedding failed: ${throwable.message}")
        throw if (throwable is EmbeddingFailedException) throwable
        else EmbeddingFailedException("Embedding failed: ${throwable.message}", throwable)
    }

    override fun close() {
        if (!closing.compareAndSet(false, true)) return
        // In-flight inference completes before teardown; queued/later calls see
        // closing and fail instead of touching a closed task.
        runCatching { inferenceThread.submit { closeLoaded() }.get() }
        inference.close()
    }

    private fun closeLoaded() {
        runCatching { embedder?.close() }
        embedder = null
        accelerator = null
    }

    companion object {
        private const val TAG = "MediaPipeEmbedding"

        /** Filename under the app's `models` directory once downloaded. */
        const val MODEL_FILE = "universal_sentence_encoder.tflite"

        const val MODEL_URL =
            "https://storage.googleapis.com/mediapipe-models/text_embedder/" +
                "universal_sentence_encoder/float32/latest/universal_sentence_encoder.tflite"

        /** Roughly 6 MB — small enough to offer over mobile data without a warning. */
        const val MODEL_BYTES = 6_300_000L

        private const val PROBE_TEXT =
            "The lamplighter walked the length of the street, and every window " +
                "he passed held a face he had known for thirty years."
        private const val PROBE_RUNS = 5
    }
}
