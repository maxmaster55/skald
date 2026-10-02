/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import android.app.Application
import com.skald.core.log.logD
import com.skald.data.llm.IsolatedVulkanGenerator
import com.skald.data.llm.LlamaJni
import com.skald.data.llm.isLiteRtLmModel
import com.skald.data.llm.workingAccelerators
import com.skald.domain.tts.narration.analysis.CharacterAnalyzer
import com.skald.domain.tts.narration.analysis.HeuristicCharacterAnalyzer
import com.skald.domain.tts.narration.analysis.LlamaCharacterAnalyzer
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Chooses which [CharacterAnalyzer] to use and locates the deep-scan model.
 *
 * The heuristic is always available; the LLM is offered only once its model has
 * been downloaded. Keeping the choice here means the session just asks for "the
 * best available analyzer" and never touches llama.cpp or file paths.
 */
@Singleton
class CharacterAnalyzerProvider @Inject constructor(
    private val application: Application,
    private val preferences: TtsPreferences,
    private val customModels: com.skald.data.models.CustomModelStore,
    private val reports: com.skald.data.compute.ComputeReports
) {

    private val isolatedVulkan = IsolatedVulkanGenerator.get(application, preferences)

    /**
     * The model the user picked, used to resolve paths and download targets.
     *
     * Seeded with the default and corrected once the persisted choice loads
     * (see [init] / [restoreSelection]) rather than read with a `runBlocking`
     * DataStore call in the constructor: this is a Hilt `@Singleton` very
     * likely resolved on the main thread the first time a screen touches it,
     * and stacking synchronous reads there is real cold-start jank.
     * [DeepScanModel.DEFAULT] is always a safe fallback — it is also what
     * every other lookup here already falls back to.
     */
    @Volatile
    var selectedModel: DeepScanModel = DeepScanModel.DEFAULT
        private set

    @Volatile
    private var selectedModelId: String = selectedModel.id

    /** Where the selected deep-scan model lives once downloaded. */
    val modelFile: File
        get() = File(File(application.filesDir, "models"), selectedLlmModel.fileName)

    val heuristic: CharacterAnalyzer = HeuristicCharacterAnalyzer()

    fun isDeepScanModelInstalled(): Boolean = modelFile.exists()

    fun isInstalled(model: DeepScanModel): Boolean =
        File(File(application.filesDir, "models"), model.fileName).exists()

    fun modelFileFor(model: DeepScanModel): File =
        File(File(application.filesDir, "models"), model.fileName)

    fun modelFileFor(model: com.skald.data.models.LlmModel): File =
        File(File(application.filesDir, "models"), model.fileName)

    fun isInstalled(model: com.skald.data.models.LlmModel): Boolean =
        modelFileFor(model).exists()

    /**
     * Every model the picker can offer: the two that ship with the app, plus
     * whatever the user added from the Hub.
     */
    fun availableModels(): List<com.skald.data.models.LlmModel> {
        awaitRestored()
        return DeepScanModel.entries.map { it.toLlmModel() } +
            cachedCustomModels.filter { it.kind == com.skald.data.models.ModelKind.GENERATION }
    }

    /** Embedders added from the Hub, for the embedding picker. */
    fun customEmbeddingModels(): List<com.skald.data.models.LlmModel> {
        awaitRestored()
        return cachedCustomModels.filter { it.kind == com.skald.data.models.ModelKind.EMBEDDING }
    }

    /** The selected model in uniform form, whether built-in or user-added. */
    val selectedLlmModel: com.skald.data.models.LlmModel
        get() = availableModels().firstOrNull { it.id == selectedModelId }
            ?: DeepScanModel.DEFAULT.toLlmModel()

    fun selectModel(model: com.skald.data.models.LlmModel) {
        awaitRestored()
        if (model.id == selectedModelId) return
        selectedModelId = model.id
        DeepScanModel.entries.firstOrNull { it.id == model.id }?.let { selectedModel = it }
        runBlocking { preferences.setDeepScanModelId(model.id) }
        logD(TAG, "deep scan model: ${model.id}")
    }

    /**
     * The model used for answering questions.
     *
     * Separate from the scan model because the two jobs pull in opposite
     * directions: the scan runs over a whole book and wants the fastest thing
     * that works, while a question is one prompt where waiting a few more
     * seconds for a better answer is usually worth it. Falls back to the scan
     * model so the common case needs no decision at all.
     */
    val qaModel: com.skald.data.models.LlmModel
        get() = availableModels().firstOrNull { it.id == qaModelId }
            ?: selectedLlmModel

    val qaModelFile: File get() = modelFileFor(qaModel)

    fun selectQaModel(model: com.skald.data.models.LlmModel?) {
        awaitRestored()
        qaModelId = model?.id.orEmpty()
        runBlocking { preferences.setQaModelId(qaModelId) }
    }

    /**
     * The model behind fast (System One) decisions: genre and character checks.
     *
     * Its own choice, because a decision is a single forward pass and the
     * trade-off differs from both other jobs — but it falls back to the
     * character model, the small fast one, so nobody has to pick it.
     */
    val decisionModel: com.skald.data.models.LlmModel
        get() = availableModels().firstOrNull { it.id == decisionModelId }
            ?: selectedLlmModel

    val decisionModelFile: File get() = modelFileFor(decisionModel)

    /** Whether [decisionModel] follows the character model rather than being chosen. */
    val decisionModelFollowsCharacters: Boolean
        get() = availableModels().none { it.id == decisionModelId }

    /** Null resets to "same as the character model". */
    fun selectDecisionModel(model: com.skald.data.models.LlmModel?) {
        awaitRestored()
        decisionModelId = model?.id.orEmpty()
        runBlocking { preferences.setDecisionModelId(decisionModelId) }
        logD(TAG, "decision model: ${decisionModelId.ifEmpty { "(follows characters)" }}")
    }

    /** Seeded empty (follow the character model); corrected by [init]. */
    @Volatile
    private var decisionModelId: String = ""

    /**
     * Seeded empty — meaning "no override, fall back to [selectedLlmModel]" —
     * and corrected once [init]'s collector loads the persisted value, rather
     * than a `runBlocking` DataStore read taken while Hilt builds this
     * singleton. An empty id already means exactly the same thing [qaModel]'s
     * fallback does, so there is nothing unsafe about the seed.
     */
    @Volatile
    private var qaModelId: String = ""

    fun removeCustomModel(model: com.skald.data.models.LlmModel) {
        modelFileFor(model).delete()
        runBlocking { customModels.remove(model.id) }
        refreshCustomModels()
        if (selectedModelId == model.id) selectModel(DeepScanModel.DEFAULT.toLlmModel())
    }

    /**
     * Snapshot of the user's added models.
     *
     * Cached rather than read per call because [modelFile] is on the path of
     * every install check the settings screen makes while recomposing, and a
     * DataStore read there would be I/O in a hot loop.
     */
    /**
     * Kept in step with the store rather than read once at construction.
     *
     * Seeded empty and filled in by [init]'s collector rather than a
     * `runBlocking` snapshot taken when Hilt built this singleton — that
     * snapshot ran on whatever thread first resolved this singleton, very
     * likely the main thread, and a synchronous DataStore read there is
     * cold-start jank. The list becomes correct within one collection cycle
     * of construction, same as it always was after a later change.
     */
    @Volatile
    private var cachedCustomModels: List<com.skald.data.models.LlmModel> = emptyList()

    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )

    /**
     * Completes once the persisted choices and the user's added models have
     * been read.
     *
     * Every model lookup waits on it. Before it existed, a lookup made in the
     * first moments after launch — the Ask screen checking for a model, say —
     * saw an empty list of added models, could not find the chosen id, and
     * fell back to the default Qwen; restoring the character model did the
     * same and then wrote that default back over the user's choice. The wait
     * is normally already over (two small DataStore reads at startup), and is
     * bounded so a wedged store degrades to the old behaviour, not a hang.
     */
    private val restored = kotlinx.coroutines.CompletableDeferred<Unit>()

    private fun awaitRestored() {
        if (restored.isCompleted) return
        runBlocking { kotlinx.coroutines.withTimeoutOrNull(RESTORE_WAIT_MS) { restored.await() } }
    }

    init {
        scope.launch {
            try {
                // Added models first: restoring a selection needs to know
                // whether its id names one of them.
                cachedCustomModels = runCatching { customModels.models.first() }
                    .getOrDefault(emptyList())
                restoreSelection()
                qaModelId = runCatching { preferences.qaModelId.first() }.getOrDefault("")
                decisionModelId = runCatching { preferences.decisionModelId.first() }.getOrDefault("")
            } finally {
                restored.complete(Unit)
            }
            customModels.models.collect { cachedCustomModels = it }
        }
    }

    fun refreshCustomModels() {
        cachedCustomModels =
            runBlocking { runCatching { customModels.models.first() }.getOrDefault(emptyList()) }
    }

    fun selectModel(model: DeepScanModel) {
        if (model == selectedModel) return
        selectedModel = model
        // Persist synchronously: the write is a single small preference and the
        // caller is the settings screen, where a few milliseconds is invisible.
        selectedModelId = model.id
        runBlocking { preferences.setDeepScanModelId(model.id) }
        logD(TAG, "deep scan model: ${model.id}")
    }

    /**
     * Layers to offload; zero is CPU-only. Shared by every llama.cpp path.
     *
     * The Vulkan branch requires [isolateAware] so that only the deep scan —
     * which routes the whole llama.cpp lifecycle through the isolated :llamavk
     * process — can ever ask for 99 layers on a Vulkan device. Callers without
     * an isolate (embeddings, the hardware report) pass false and only ever get
     * the pre-existing OpenCL Adreno/Intel path or zero.
     */
    fun gpuLayers(isolateAware: Boolean = false): Int {
        val wanted = runCatching { runBlocking { preferences.gpuAcceleration.first() } }
            .getOrDefault(true)
        val accelerators = LlamaJni.workingAccelerators()
        // Offloading to a device that registered but cannot allocate is what
        // segfaults the process, so the probe is the authority here — the
        // setting can only turn acceleration off, never force it on.
        //
        // There used to be a vendor allowlist below this: ggml's OpenCL backend
        // called exit(1) on any GPU family that was neither Adreno nor Intel, so
        // every Mali device had to be kept away from it by name. The bundled
        // backend drops an unsupported device with a warning instead (the
        // shipped libskald_llama.so carries "ggml_opencl: drop unsupported
        // device"), so the allowlist now only excludes hardware that works —
        // which is most of the phones running the models on the browser page.
        // workingAccelerators() actually allocates on the device, and that
        // remains the sole authority.
        val hasVulkan = LlamaJni.hasWorkingVulkan()
        // Vulkan is now enabled for Vulkan 1.1 drivers (see ggml-vulkan.cpp).
        // The Vulkan branch is only reachable by isolate-aware callers (deep scan).
        // Non-isolate callers (embeddings) must never receive nGpuLayers=99 for Vulkan.
        return if (wanted && hasVulkan && isolateAware && !isolatedVulkan.vulkanIsolateFailed()) {
            // Probe in background; the isolate caches the result
            scope.launch { isolatedVulkan.probeVulkan(modelFile.absolutePath) }
            99
        } else if (wanted && accelerators.isNotEmpty()) {
            99
        } else 0
    }

    /**
     * Measures every installed generation model, not only whichever is
     * currently assigned to Characters or Questions.
     *
     * The old version tested exactly the two selected models, so an installed
     * third model — or the common case of the same model doing both jobs —
     * either sat on "Not tested" forever or got measured twice for the same
     * answer. One pass per distinct file fixes both: every card gets a number,
     * and nothing is timed more than once. [applyModelPriority]'s "Speed" mode
     * also depends on this — it can only ever recommend a model that has
     * actually been measured, so an uninstalled-but-untested model is
     * invisible to it by design, and an installed-but-untested one should not
     * be.
     */
    suspend fun probeAllGenerationModels() {
        availableModels()
            .filter { isInstalled(it) }
            .distinctBy { it.id }
            .forEach { model -> runCatching { probeGeneration(model) } }
    }

    /**
     * Measures one generation model and publishes what it found.
     *
     * The two runtimes need different treatment and get it. A LiteRT bundle can
     * genuinely choose between GPU and CPU, so both are timed. GGUF cannot: on
     * this class of phone llama.cpp registers no usable GPU at all, and timing
     * the CPU against itself would be theatre. That case states *why* there is
     * nothing to choose rather than flattening it to "CPU".
     */
    private suspend fun probeGeneration(model: com.skald.data.models.LlmModel) {
        val file = modelFileFor(model)
        if (!file.exists()) return

        val isLiteRt = model.fileName.endsWith(".task", ignoreCase = true) ||
            model.fileName.endsWith(".litertlm", ignoreCase = true)

        // The job field is nominal here: a generation model is the same engine
        // regardless of which job it is currently assigned to, and the settings
        // screen looks reports up by model id, not by job.
        val job = com.skald.data.compute.ComputeJob.CHARACTERS

        val report = if (isLiteRt) {
            val engine = com.skald.data.llm.LiteRtLmEngine(application.cacheDir)
            com.skald.data.compute.ComputeReports.from(
                job = job,
                engineId = model.id,
                runtime = "LiteRT-LM",
                timings = engine.probe(file),
                unavailable = mapOf(
                    com.skald.data.compute.Backend.NNAPI to
                        "LiteRT-LM reaches the GPU through OpenCL, not through NNAPI"
                )
            )
        } else {
            val timings = mutableMapOf<com.skald.data.compute.Backend, Result<Double>>()
            val unavailable = mutableMapOf(
                com.skald.data.compute.Backend.NNAPI to
                    "GGUF/llama.cpp has no NNAPI backend"
            )
            val notes = mutableMapOf<com.skald.data.compute.Backend, String>()

            timings[com.skald.data.compute.Backend.CPU] =
                benchmarkLocalGeneration(file, nGpuLayers = 0)
            notes[com.skald.data.compute.Backend.CPU] = "Warm-model short generation"

            val gpuWanted = runCatching { preferences.gpuAcceleration.first() }
                .getOrDefault(true)
            val vulkanReady = gpuWanted && LlamaJni.hasWorkingVulkan() &&
                !isolatedVulkan.vulkanIsolateFailed()
            val localGpuLayers = gpuLayers(isolateAware = false)

            when {
                vulkanReady -> {
                    timings[com.skald.data.compute.Backend.GPU] =
                        benchmarkIsolatedGeneration(file)
                    notes[com.skald.data.compute.Backend.GPU] =
                        "Warm-model short generation through isolated Vulkan"
                }
                localGpuLayers > 0 -> {
                    timings[com.skald.data.compute.Backend.GPU] =
                        benchmarkLocalGeneration(file, nGpuLayers = localGpuLayers)
                    notes[com.skald.data.compute.Backend.GPU] =
                        "Warm-model short generation through llama.cpp GPU offload"
                }
                else -> unavailable[com.skald.data.compute.Backend.GPU] =
                    "No GPU passed the llama.cpp allocation probe on this device"
            }

            com.skald.data.compute.ComputeReports.from(
                job = job,
                engineId = model.id,
                runtime = "llama.cpp",
                timings = timings,
                unavailable = unavailable,
                notes = notes
            )
        }
        reports.publish(report)
    }

    private suspend fun benchmarkLocalGeneration(
        file: File,
        nGpuLayers: Int
    ): Result<Double> = runCatching {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val handle = LlamaJni.nativeInit(
                modelPath = file.absolutePath,
                nCtx = BENCHMARK_CONTEXT,
                nGpuLayers = nGpuLayers,
                nThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
                seed = 0
            )
            check(handle != 0L) { "llama.cpp could not load this model" }
            try {
                requireUsefulGeneration(LlamaJni.nativeGenerate(handle, BENCHMARK_PROMPT, BENCHMARK_TOKENS))
                val started = System.nanoTime()
                requireUsefulGeneration(LlamaJni.nativeGenerate(handle, BENCHMARK_PROMPT, BENCHMARK_TOKENS))
                (System.nanoTime() - started) / 1e6
            } finally {
                LlamaJni.nativeFree(handle)
            }
        }
    }

    private suspend fun benchmarkIsolatedGeneration(file: File): Result<Double> = runCatching {
        val handle = isolatedVulkan.loadModel(
            modelPath = file.absolutePath,
            nCtx = BENCHMARK_CONTEXT,
            nGpuLayers = 99,
            nThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
            seed = 0
        ) ?: error("Vulkan could not load this GGUF model")
        try {
            check(
                !isolatedVulkan.generateWithHandle(handle, BENCHMARK_PROMPT, BENCHMARK_TOKENS)
                    .isNullOrBlank()
            ) { "Vulkan returned no output" }
            val started = System.nanoTime()
            check(
                !isolatedVulkan.generateWithHandle(handle, BENCHMARK_PROMPT, BENCHMARK_TOKENS)
                    .isNullOrBlank()
            ) { "Vulkan returned no output" }
            (System.nanoTime() - started) / 1e6
        } finally {
            isolatedVulkan.freeHandle(handle)
        }
    }

    private fun requireUsefulGeneration(output: ByteArray?) {
        check(output != null && output.isNotEmpty()) { "llama.cpp returned no output" }
    }

    /**
     * The model-backed analyzer, or null if its model is not installed or this
     * device cannot run the native library. The caller falls back to [heuristic]
     * in that case.
     */
    fun deepScanAnalyzer(): CharacterAnalyzer? {
        val llmOk = LlamaJni.available
        val installed = isDeepScanModelInstalled()
        // Read "is Vulkan usable" exactly once. gpuLayers(isolateAware=true) can
        // only return 99 for Vulkan while this is true, so computing it before
        // the call and reusing the same value for useIsolate makes the pairing
        // airtight: a Vulkan-99 result always comes back with the isolate, never
        // with a local nativeInit in the main process.
        val vulkanOk = LlamaJni.hasWorkingVulkan() && !isolatedVulkan.vulkanIsolateFailed()
        val layers = gpuLayers(isolateAware = vulkanOk)
        val useIsolate = layers > 0 && vulkanOk
        // Same non-suspend read pattern as gpuLayers(). Defaults to on, matching
        // the preference's own default, if the store cannot be read.
        val fastDecisions = runCatching { runBlocking { preferences.fastDecisions.first() } }
            .getOrDefault(true)
        // With fast decisions on, verification reads logits from the user's
        // decision model, so that is the file the analyzer must load. A LiteRT
        // bundle can't give logits, so it keeps the character model instead.
        val decisionFile = decisionModelFile
        val useDecisionFile = fastDecisions && decisionFile.exists() && !decisionFile.isLiteRtLmModel()
        val analyzerFile = if (useDecisionFile) decisionFile else modelFile
        // llama.cpp cannot open a LiteRT bundle at all; offering one here made
        // every deep scan fail its load and quietly fall back to heuristics.
        val analyzerReady = (if (useDecisionFile) true else installed) && !analyzerFile.isLiteRtLmModel()
        logD(TAG, "deepScanAnalyzer: llmOk=$llmOk installed=$installed layers=$layers useIsolate=$useIsolate model=${analyzerFile.absolutePath} (${if (useDecisionFile) "decision" else "character"} model)")
        return if (llmOk && analyzerReady) {
            LlamaCharacterAnalyzer(
                application,
                analyzerFile,
                gpuLayers = layers,
                isolatedVulkan = if (useIsolate) isolatedVulkan else null,
                useDecisions = fastDecisions
            )
        } else null
    }

    /**
     * Loads the persisted deep-scan model choice and corrects it in place.
     *
     * Runs off the constructing thread (launched from [init] on
     * [kotlinx.coroutines.Dispatchers.IO]) rather than blocking it with
     * `runBlocking`, since [selectedModel] is already safely seeded with
     * [DeepScanModel.DEFAULT] until this completes.
     */
    private suspend fun restoreSelection() {
        val id = preferences.deepScanModelId.first()
        val builtIn = DeepScanModel.entries.firstOrNull { it.id == id }
        when {
            builtIn != null -> {
                selectedModel = builtIn
                selectedModelId = id
            }
            // A model added from the Hub. It is not a DeepScanModel, so
            // [selectedModel] keeps the default; everything that resolves files
            // goes through [selectedLlmModel], which finds it by id.
            cachedCustomModels.any { it.id == id } -> selectedModelId = id
            else -> {
                // Persisted value pointed at a model that no longer exists;
                // write the default back so the setting and the catalog agree.
                val model = DeepScanModel.DEFAULT
                if (id.isNotEmpty()) preferences.setDeepScanModelId(model.id)
                selectedModel = model
                selectedModelId = model.id
            }
        }
    }

    private companion object {
        const val TAG = "CharacterAnalyzerProvider"
        const val RESTORE_WAIT_MS = 2_000L
        const val BENCHMARK_CONTEXT = 512
        const val BENCHMARK_TOKENS = 8
        const val BENCHMARK_PROMPT =
            "<|im_start|>user\nReply with one word: hello.<|im_end|>\n<|im_start|>assistant\n"
    }
}
