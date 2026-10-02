/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis

import android.app.Application
import com.skald.data.embeddings.EmbeddingModel
import com.skald.data.embeddings.LlamaEmbeddingEngine
import com.skald.data.compute.Backend
import com.skald.data.compute.ComputeJob
import com.skald.data.compute.ComputeReports
import com.skald.data.embeddings.EmbeddingRuntime
import com.skald.data.llm.LlamaJni
import com.skald.data.llm.IsolatedVulkanGenerator
import com.skald.data.llm.workingAccelerators
import com.skald.data.embeddings.NnApiEmbeddingEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import com.skald.domain.analysis.EmbeddingEngine
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hands out the best embedding engine currently available.
 *
 * Callers ask for "the engine" and index or search with whatever they get. The
 * only thing they must do is store [EmbeddingEngine.id] beside each vector,
 * which is what makes swapping the model safe: after a switch the old rows no
 * longer match the active id, the EMBEDDING stage sees a book with no vectors
 * for the current engine, and re-indexes it in the background.
 */
@Singleton
class EmbeddingEngineProvider @Inject constructor(
    private val application: Application,
    private val hashing: HashingEmbeddingEngine,
    private val preferences: com.skald.data.tts.TtsPreferences,
    private val analyzers: com.skald.data.tts.CharacterAnalyzerProvider,
    private val reports: com.skald.data.compute.ComputeReports
) {

    enum class Use { INTERACTIVE, BACKGROUND_ANALYSIS }

    /**
     * The user's chosen embedder, cached because [engine] is called on the hot
     * path of every indexed chunk and a DataStore read there would be file I/O
     * in a loop.
     */
    @Volatile
    private var selectedId: String = runBlocking {
        runCatching { preferences.embeddingModelId.first() }
            .getOrDefault(EmbeddingModel.DEFAULT.id)
    }

    /**
     * Every embedder on offer: the four built in, plus any the user added from
     * the Hub that was recognised as an embedding model.
     */
    fun choices(): List<EmbeddingChoice> =
        EmbeddingModel.entries.map { EmbeddingChoice.of(it) } +
            analyzers.customEmbeddingModels().map { EmbeddingChoice.of(it) }

    val selectedModel: EmbeddingChoice
        get() = choices().firstOrNull { it.id == selectedId }
            ?: EmbeddingChoice.of(EmbeddingModel.DEFAULT)

    @Synchronized
    fun selectModel(model: EmbeddingChoice) {
        if (model.id == selectedId) return
        // Release the old native context before the id changes, or the handle
        // leaks and the next embed loads a second model alongside it.
        release()
        selectedId = model.id
        runBlocking { preferences.setEmbeddingModelId(model.id) }
    }

    fun modelFileFor(model: EmbeddingChoice): File? = model.fileName?.let {
        File(File(application.filesDir, "models"), it)
    }

    fun isInstalled(model: EmbeddingChoice): Boolean =
        !model.requiresDownload || modelFileFor(model)?.exists() == true

    val modelFile: File
        get() = modelFileFor(selectedModel)
            ?: File(File(application.filesDir, "models"), LlamaEmbeddingEngine.MODEL_FILE)

    fun isSemanticModelInstalled(): Boolean =
        selectedModel.requiresDownload && modelFile.exists()

    @Volatile
    private var semantic: LlamaEmbeddingEngine? = null

    @Volatile
    private var nnApi: NnApiEmbeddingEngine? = null

    @Volatile
    private var mediaPipe: MediaPipeEmbeddingEngine? = null

    /** Separate policy instance: background indexing never inherits a UI-selected GPU. */
    @Volatile
    private var backgroundMediaPipe: MediaPipeEmbeddingEngine? = null

    /**
     * The active engine. Re-checked each call rather than cached at startup, so
     * finishing the download switches the pipeline over without a restart.
     *
     * Three semantic engines are available:
     *   - LlamaEmbeddingEngine (GGUF via llama.cpp) for BGE models
     *   - NnApiEmbeddingEngine (TFLite via NNAPI) for MiniLM-L6
     *   - HashingEmbeddingEngine (no model) as fallback
     */
    // Synchronized because the indexer, the search screen and the settings
    // screen all call this from different threads: unguarded, two callers both
    // saw a null cache, both built an engine, and the loser's native context
    // leaked. Creation is cheap (models load lazily on first embed), so holding
    // the monitor across it is fine.
    @Synchronized
    fun engine(use: Use = Use.INTERACTIVE): EmbeddingEngine {
        val model = selectedModel
        // The built-in engine is a deliberate choice, not only a fallback — and
        // a chosen model whose file is missing falls back to it rather than
        // failing, so search keeps working while a download finishes.
        if (!model.requiresDownload || !isSemanticModelInstalled()) {
            semantic?.close()
            semantic = null
            nnApi?.close()
            nnApi = null
            mediaPipe?.close()
            mediaPipe = null
            backgroundMediaPipe?.close()
            backgroundMediaPipe = null
            return hashing
        }
        return when (model.runtime) {
            EmbeddingRuntime.MEDIAPIPE -> when (use) {
                Use.INTERACTIVE -> mediaPipe ?: MediaPipeEmbeddingEngine(
                    context = application,
                    modelFile = modelFile,
                    id = model.id,
                    dimension = model.dimension,
                    reports = reports,
                    allowGpu = true
                ).also { mediaPipe = it }
                Use.BACKGROUND_ANALYSIS -> backgroundMediaPipe ?: MediaPipeEmbeddingEngine(
                    context = application,
                    modelFile = modelFile,
                    id = model.id,
                    dimension = model.dimension,
                    // A forced headless policy is not a hardware benchmark and
                    // must not overwrite an interactive CPU-vs-GPU report.
                    reports = null,
                    allowGpu = false
                ).also { backgroundMediaPipe = it }
            }
            EmbeddingRuntime.TFLITE -> nnApi ?: NnApiEmbeddingEngine(
                context = application,
                modelFile = modelFile,
                id = model.id,
                dimension = model.dimension,
                reports = reports
            ).also { nnApi = it }
            else -> semantic ?: run {
                val isolate = IsolatedVulkanGenerator.get(application, preferences)
                val useVulkan = LlamaJni.hasWorkingVulkan() &&
                    !isolate.vulkanIsolateFailed() &&
                    analyzers.gpuLayers(isolateAware = true) > 0
                LlamaEmbeddingEngine(
                    modelFile = modelFile,
                    id = model.id,
                    dimension = model.dimension,
                    // OpenCL remains available as a safe in-process path when
                    // Vulkan is not proven. Vulkan always stays in :llamavk.
                    gpuLayers = if (useVulkan) 0 else analyzers.gpuLayers(isolateAware = false),
                    isolatedVulkan = isolate.takeIf { useVulkan }
                ).also {
                    semantic = it
                    reportLlama(model.id, useVulkan)
                }
            }
        }
    }

    /**
     * llama.cpp has no backend to race, so the report is built from what the
     * runtime says rather than from a timing run.
     *
     * Timing CPU against CPU would be theatre. What the user needs to know here
     * is *why* there is nothing to choose: the accelerator list is empty, or it
     * holds a GPU this build cannot use. Both are stated rather than flattened
     * into "CPU".
     */
    private fun reportLlama(engineId: String, isolatedGpu: Boolean = false) {
        // Keep a real benchmark when one has already been run. Engine creation
        // happens whenever the selected model changes and used to overwrite the
        // measured row with a capability-only report whose timing map was
        // empty, making the model appear untested again in Hardware ranking.
        if (reports.reports.value[engineId]?.trials?.any { it.msPerOp != null } == true) return
        val working = LlamaJni.workingAccelerators()
        val gpuNote = if (working.isEmpty()) {
            "No GPU passed the allocation probe — Vulkan 1.1+ or OpenCL (Adreno/Intel only)"
        } else {
            val vulkan = working.firstOrNull { it.name.startsWith("Vulkan", ignoreCase = true) }
            if (isolatedGpu) {
                "Offloading embedding through isolated ${vulkan?.name ?: "Vulkan"}"
            } else {
                "Registered as ${working.first().name} but not used for embeddings"
            }
        }
        reports.publish(
            ComputeReports.from(
                job = ComputeJob.SEARCH,
                engineId = engineId,
                runtime = "llama.cpp",
                timings = emptyMap(),
                unavailable = mapOf(
                    Backend.CPU to "Running — llama.cpp offers no alternative to race it against",
                    Backend.NNAPI to "llama.cpp has no NNAPI backend",
                    Backend.GPU to gpuNote
                )
            )
        )
    }

    /**
     * Loads [model] on its own, races its backends, and throws the engine away.
     *
     * The settings screen lists every embedder it can offer, but only one of
     * them is ever loaded — so a hardware test that measured "the engine" filled
     * in exactly one card and left the rest reading "Not tested" however often
     * it was run. This builds each model in turn instead, purely for the report
     * its load publishes, and never touches the engine the app is using.
     *
     * A model whose file is not on disk cannot be measured, and says so rather
     * than being reported as unsupported.
     */
    suspend fun probe(model: EmbeddingChoice) {
        val file = modelFileFor(model)
        if (!model.requiresDownload || file?.exists() != true) return
        val engine = when (model.runtime) {
            EmbeddingRuntime.MEDIAPIPE -> MediaPipeEmbeddingEngine(
                context = application,
                modelFile = file,
                id = model.id,
                dimension = model.dimension,
                reports = reports
            )
            EmbeddingRuntime.TFLITE -> NnApiEmbeddingEngine(
                context = application,
                modelFile = file,
                id = model.id,
                dimension = model.dimension,
                reports = reports
            )
            // GGUF has a real CPU path and, where the allocation probe approves
            // it, a real GPU path. Benchmark both rather than publishing an
            // empty capability row: ranking needs an execution time, and a
            // successful isolated embed is the only honest proof that Vulkan
            // actually executed this particular model.
            else -> return probeLlamaEmbedding(model, file)
        }
        // The race happens on first load, which is what embed() triggers.
        runCatching { engine.embed(PROBE_TEXT) }
        runCatching { engine.close() }
    }

    private suspend fun probeLlamaEmbedding(model: EmbeddingChoice, file: File) {
        val timings = mutableMapOf<Backend, Result<Double>>()
        val unavailable = mutableMapOf(
            Backend.NNAPI to "GGUF/llama.cpp has no NNAPI backend"
        )
        val notes = mutableMapOf<Backend, String>()

        timings[Backend.CPU] = benchmarkLocalEmbedding(model, file, gpuLayers = 0)
        notes[Backend.CPU] = "Warm-model embedding time"

        val isolate = IsolatedVulkanGenerator.get(application, preferences)
        val vulkanReady = LlamaJni.hasWorkingVulkan() &&
            !isolate.vulkanIsolateFailed() &&
            analyzers.gpuLayers(isolateAware = true) > 0
        val localGpuLayers = analyzers.gpuLayers(isolateAware = false)

        when {
            vulkanReady -> {
                timings[Backend.GPU] = benchmarkIsolatedEmbedding(model, file, isolate)
                notes[Backend.GPU] = "Warm-model embedding through isolated Vulkan"
            }
            localGpuLayers > 0 -> {
                timings[Backend.GPU] = benchmarkLocalEmbedding(model, file, localGpuLayers)
                notes[Backend.GPU] = "Warm-model embedding through llama.cpp GPU offload"
            }
            else -> unavailable[Backend.GPU] =
                "No GPU passed the llama.cpp allocation probe on this device"
        }

        reports.publish(
            ComputeReports.from(
                job = ComputeJob.SEARCH,
                engineId = model.id,
                runtime = "llama.cpp",
                timings = timings,
                unavailable = unavailable,
                notes = notes
            )
        )
    }

    private suspend fun benchmarkLocalEmbedding(
        model: EmbeddingChoice,
        file: File,
        gpuLayers: Int
    ): Result<Double> = runCatching {
        val engine = LlamaEmbeddingEngine(
            modelFile = file,
            id = model.id,
            dimension = model.dimension,
            gpuLayers = gpuLayers
        )
        try {
            requireUsefulEmbedding(engine.embedDocument(PROBE_TEXT), model.dimension)
            val started = System.nanoTime()
            requireUsefulEmbedding(engine.embedDocument(PROBE_TEXT), model.dimension)
            (System.nanoTime() - started) / 1e6
        } finally {
            engine.close()
        }
    }

    private suspend fun benchmarkIsolatedEmbedding(
        model: EmbeddingChoice,
        file: File,
        isolate: IsolatedVulkanGenerator
    ): Result<Double> = runCatching {
        val handle = isolate.loadModel(
            modelPath = file.absolutePath,
            nCtx = LlamaEmbeddingEngine.N_CTX,
            nGpuLayers = 99,
            nThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
            seed = 0
        ) ?: error("Vulkan could not load this GGUF model")
        try {
            val text = if (model.id.contains("nomic", ignoreCase = true)) {
                LlamaEmbeddingEngine.NOMIC_DOCUMENT_PREFIX + PROBE_TEXT
            } else {
                PROBE_TEXT
            }
            requireUsefulEmbedding(
                isolate.embedWithHandle(handle, text)
                    ?: error("Vulkan returned no embedding"),
                model.dimension
            )
            val started = System.nanoTime()
            requireUsefulEmbedding(
                isolate.embedWithHandle(handle, text)
                    ?: error("Vulkan returned no embedding"),
                model.dimension
            )
            (System.nanoTime() - started) / 1e6
        } finally {
            isolate.freeHandle(handle)
        }
    }

    private fun requireUsefulEmbedding(vector: FloatArray, expectedDimension: Int) {
        check(vector.isNotEmpty()) { "Embedding was empty" }
        if (expectedDimension > 0) {
            check(vector.size == expectedDimension) {
                "Embedding width ${vector.size} did not match $expectedDimension"
            }
        }
        check(vector.any { it.isFinite() && it != 0f }) {
            "Embedding contained no usable values"
        }
    }

    /** Frees the model's native memory; the next [engine] call reloads it. */
    @Synchronized
    fun release() {
        // close(), not release(): a caller still holding the discarded engine
        // must fail its next embed rather than silently reload the model into a
        // context nobody will free. LlamaEmbeddingEngine waits for any embed in
        // flight before freeing.
        semantic?.close()
        semantic = null
        nnApi?.close()
        nnApi = null
        mediaPipe?.close()
        mediaPipe = null
        backgroundMediaPipe?.close()
        backgroundMediaPipe = null
    }

    private companion object {
        /** Long enough to exercise a full chunk-sized graph, short enough to time. */
        const val PROBE_TEXT =
            "The lamplighter walked the length of the street, and every window " +
                "he passed held a face he had known for thirty years."
    }
}

/**
 * One selectable embedder, whichever source it came from.
 *
 * A built-in entry and a model pulled off the Hub are the same thing to
 * everything downstream — a file, an id and a width — so they are flattened into
 * one type rather than the picker carrying two parallel lists.
 */
data class EmbeddingChoice(
    val id: String,
    val displayName: String,
    val description: String,
    val fileName: String?,
    val url: String?,
    val bytes: Long,
    val dimension: Int,
    val userAdded: Boolean,
    /** Which stack loads it, and so which hardware it can reach. */
    val runtime: EmbeddingRuntime = EmbeddingRuntime.LLAMA
) {
    val requiresDownload: Boolean get() = fileName != null

    /** Hardware beyond the CPU this model could use. Empty means CPU only. */
    val accelerators: Set<com.skald.data.embeddings.Accelerator> get() = runtime.accelerators

    companion object {
        fun of(model: EmbeddingModel) = EmbeddingChoice(
            id = model.id,
            displayName = model.displayName,
            description = model.description,
            fileName = model.fileName,
            url = model.url,
            bytes = model.bytes,
            dimension = model.dimension,
            userAdded = false,
            runtime = model.runtime
        )

        /**
         * A model from the Hub declares no embedding width, so the engine reports
         * whatever the first vector turns out to be. Nothing depends on the
         * declared number — stored vectors record their own length.
         */
        fun of(model: com.skald.data.models.LlmModel) = EmbeddingChoice(
            id = model.id,
            displayName = model.displayName,
            description = model.description,
            fileName = model.fileName,
            url = model.url,
            bytes = model.bytes,
            dimension = 0,
            userAdded = true,
            // Derived from the file, not assumed: the browser can now return
            // TFLite as well as GGUF, and handing a .tflite to llama.cpp gets a
            // download that only fails once the user selects it.
            runtime = if (model.fileName.endsWith(".tflite", ignoreCase = true)) {
                EmbeddingRuntime.TFLITE
            } else {
                EmbeddingRuntime.LLAMA
            }
        )
    }
}
