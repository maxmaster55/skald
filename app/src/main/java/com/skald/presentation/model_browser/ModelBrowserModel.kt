/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.model_browser

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.analysis.EmbeddingChoice
import com.skald.data.analysis.EmbeddingEngineProvider
import com.skald.data.models.CustomModelStore
import com.skald.data.models.HuggingFaceCatalog
import com.skald.data.models.HuggingFaceFile
import com.skald.data.models.HuggingFaceRepo
import com.skald.data.embeddings.Accelerator
import com.skald.data.models.ModelFormat
import com.skald.data.models.HuggingFaceSuggestion
import com.skald.data.models.LlmModel
import com.skald.data.models.RecommendationTier
import android.app.ActivityManager
import android.content.Context
import com.skald.data.models.ModelKind
import com.skald.data.models.curatedSuggestions
import com.skald.data.tts.CharacterAnalyzerProvider
import com.skald.data.tts.TtsInstallState
import com.skald.data.tts.service.ModelDownloadService
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A model download in flight, keyed by the model id it produces. */
@Immutable
data class DownloadingFile(
    val modelId: String,
    val fraction: Float
)

@Immutable
data class ModelBrowserState(
    val query: String = "",

    /**
     * Hardware tags the results are narrowed to. Empty means "no preference",
     * which searches every format the app can load rather than none of them.
     */
    val tags: Set<Accelerator> = emptySet(),

    /** Jobs the results are narrowed to. Empty means every job. */
    val kinds: Set<ModelKind> = emptySet(),
    val search: RepoSearch = RepoSearch.Idle,

    /** Shown on an empty search box; verified models that work in this app. */
    val suggestions: List<HuggingFaceSuggestion> = emptyList(),

    /** Device RAM available in bytes. */
    val deviceRamBytes: Long = 0L,

    /** The repo whose files are open, if any. */
    val repoFiles: RepoFiles = RepoFiles.Closed,

    /** Recommendation tiers for displayed files, keyed by file name. */
    val fileRecommendations: Map<String, RecommendationTier> = emptyMap(),

    /** Models the user added from the Hub. */
    val added: List<LlmModel> = emptyList(),

    /** Ids whose GGUF is on disk. */
    val installedIds: Set<String> = emptySet(),

    /** The model the deep scan is currently set to use. */
    val activeModelId: String? = null,

    /** The download the service is running, if any. */
    val downloading: DownloadingFile? = null,

    /** Readable reason the last download failed, or null. */
    val downloadError: String? = null
)

/**
 * Search the Hugging Face Hub for a GGUF model and add it to the picker.
 *
 * The app ships two models that are known to work; this exists because "known to
 * work" is a judgement that goes stale, and a reader with a faster phone should
 * not have to wait for a release to run a bigger model.
 */
@HiltViewModel
class ModelBrowserModel @Inject constructor(
    private val catalog: HuggingFaceCatalog,
    private val store: CustomModelStore,
    private val analyzers: CharacterAnalyzerProvider,
    private val embeddings: EmbeddingEngineProvider,
    application: Application
) : ViewModel() {

    private val modelsDir = File(application.filesDir, "models")
    private val deviceRamBytes = getDeviceRamBytes(application)

    private val _state = MutableStateFlow(ModelBrowserState())
    val state = _state.asStateFlow()

    private var searchJob: Job? = null

    init {
        _state.update { it.copy(deviceRamBytes = deviceRamBytes) }
        _state.update { it.copy(suggestions = curatedSuggestions()) }
        search()

        viewModelScope.launch(Dispatchers.Default) {
            store.models.collectLatest { models ->
                val installed = models
                    .filter { File(modelsDir, it.fileName).exists() }
                    .map { it.id }
                    .toSet()
                _state.update {
                    it.copy(
                        added = models,
                        installedIds = installed,
                        activeModelId = analyzers.selectedLlmModel.id
                    )
                }
            }
        }

        // Progress comes from the download service, which owns the download; the
        // browser only mirrors it so a row can render live progress and cancel.
        viewModelScope.launch {
            ModelDownloadService.deepScanState.collect { tagged ->
                val install = tagged?.second

                // Only a download this screen started should ever move the active
                // model: state.downloading is scoped to addOrDownload, so a deep
                // scan download kicked off elsewhere (e.g. the AI settings picker
                // re-fetching an already-selected model) is still mirrored here for
                // progress but never triggers a selection change.
                if (install is TtsInstallState.Installed) {
                    _state.value.downloading?.modelId
                        ?.let { id -> _state.value.added.firstOrNull { it.id == id } }
                        ?.let { completed -> autoSelect(completed) }
                }

                _state.update { state ->
                    when (install) {
                        is TtsInstallState.Downloading -> state.copy(
                            downloading = state.downloading?.copy(fraction = install.fraction),
                            downloadError = null
                        )
                        is TtsInstallState.Installed -> state.copy(
                            downloading = null,
                            downloadError = null,
                            installedIds = state.installedIds + (state.downloading?.modelId ?: ""),
                            activeModelId = analyzers.selectedLlmModel.id
                        )
                        is TtsInstallState.Failed -> state.copy(
                            downloading = null,
                            downloadError = readableError(install.cause)
                        )
                        is TtsInstallState.Extracting -> state
                        null -> state
                    }
                }
            }
        }
    }

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
    }

    /** Toggle one hardware tag and re-run the search under it. */
    fun toggleTag(tag: Accelerator) {
        _state.update { state ->
            state.copy(
                tags = if (tag in state.tags) state.tags - tag else state.tags + tag
            )
        }
        search()
    }

    /**
     * Runs the current query, or browses the most-downloaded models when there
     * is no query.
     *
     * An empty field used to mean an empty page, which made the browser useless
     * until you already knew what you were looking for — the least likely thing
     * to be true of someone opening a model browser.
     */
    /** Toggle one job filter and re-run the search under it. */
    fun toggleKind(kind: ModelKind) {
        _state.update { state ->
            state.copy(
                kinds = if (kind in state.kinds) state.kinds - kind else state.kinds + kind
            )
        }
        search()
    }

    fun search() {
        val query = _state.value.query.trim()

        searchJob?.cancel()
        _state.update {
            it.copy(
                search = ModelBrowserMachine.reduce(it.search, SearchEvent.Start),
                repoFiles = ModelBrowserMachine.reduce(it.repoFiles, FilesEvent.Close)
            )
        }
        searchJob = viewModelScope.launch(Dispatchers.Default) {
            catalog.search(
                query,
                formats = _state.value.tags.formats(),
                kinds = _state.value.kinds
            )
                .onSuccess { repos ->
                    _state.update {
                        it.copy(search = ModelBrowserMachine.reduce(it.search, SearchEvent.Loaded(repos)))
                    }
                }
                .onFailure { failure ->
                    _state.update {
                        it.copy(
                            search = ModelBrowserMachine.reduce(
                                it.search,
                                SearchEvent.Failed(failure.message ?: failure::class.java.name)
                            )
                        )
                    }
                }
        }
    }

    fun openRepo(repo: HuggingFaceRepo) {
        _state.update { it.copy(repoFiles = ModelBrowserMachine.reduce(it.repoFiles, FilesEvent.Open(repo))) }
        viewModelScope.launch(Dispatchers.Default) {
            catalog.ggufFiles(repo.id, formats = _state.value.tags.formats())
                .onSuccess { files ->
                    updateFileRecommendations(files)
                    _state.update {
                        it.copy(repoFiles = ModelBrowserMachine.reduce(it.repoFiles, FilesEvent.Loaded(repo, files)))
                    }
                }
                .onFailure { failure ->
                    _state.update {
                        it.copy(
                            repoFiles = ModelBrowserMachine.reduce(
                                it.repoFiles,
                                FilesEvent.Failed(repo, failure.message ?: failure::class.java.name)
                            )
                        )
                    }
                }
        }
    }

    fun closeRepo() = _state.update { it.copy(repoFiles = ModelBrowserMachine.reduce(it.repoFiles, FilesEvent.Close)) }

    /**
     * Adds [file] to the picker and starts its download. A model that is already
     * added but not yet installed is simply downloaded again; one that is on
     * disk is ignored. Only one download runs at a time.
     */
    fun addOrDownload(file: HuggingFaceFile, onDownload: (LlmModel) -> Unit) {
        if (_state.value.downloading != null) return
        val modelId = "hf:${file.repoId}:${file.fileName}"
        if (_state.value.installedIds.contains(modelId)) return

        val existing = _state.value.added.firstOrNull { it.id == modelId }
        _state.update {
            it.copy(downloading = DownloadingFile(modelId, 0f), downloadError = null)
        }

        if (existing != null) {
            onDownload(existing)
        } else {
            val model = toLlmModel(file)
            viewModelScope.launch(Dispatchers.Default) {
                // A DataStore write failure must not take the app down with it —
                // surface it as the same readable error as a failed download.
                runCatching { store.add(model) }
                    .onSuccess { onDownload(model) }
                    .onFailure { failure ->
                        _state.update {
                            it.copy(downloading = null, downloadError = readableError(failure))
                        }
                    }
            }
        }
    }

    /** Stops the running download and hides its progress. */
    fun cancelDownload() = _state.update { it.copy(downloading = null) }

    fun remove(model: LlmModel) = viewModelScope.launch(Dispatchers.Default) {
        store.remove(model.id)
    }

    /**
     * Makes a model that just finished downloading the active one for its job,
     * so downloading is the whole gesture and picking it again on another
     * screen is not required.
     *
     * Only ever called from a successful [TtsInstallState.Installed] event — a
     * failed or cancelled download must never touch the current selection, so
     * this is not wired to any other state.
     *
     * Both jobs this can touch — the deep scan and the search embedder — only
     * run between narration sessions (scanning a chapter on import, indexing
     * for search), never while audio is actually being generated or played.
     * The active TTS voice itself is a separate system this browser does not
     * manage. So there is nothing here that would interrupt playback, and the
     * switch is safe to apply immediately rather than deferring it until the
     * app is idle.
     */
    private fun autoSelect(model: LlmModel) {
        viewModelScope.launch(Dispatchers.Default) {
            when (model.kind) {
                ModelKind.GENERATION -> analyzers.selectModel(model)
                ModelKind.EMBEDDING -> embeddings.selectModel(EmbeddingChoice.of(model))
            }
        }
    }

    private fun toLlmModel(file: HuggingFaceFile): LlmModel = LlmModel(
        // Repo plus filename, so two quantisations of the same repo are
        // distinct entries rather than overwriting each other.
        id = "hf:${file.repoId}:${file.fileName}",
        displayName = "${file.repoId.substringAfterLast('/')} · ${file.fileName.removeSuffix(".gguf")}",
        // Flattened, because the models directory is flat and a repo id
        // contains a slash.
        fileName = "${file.repoId.replace('/', '_')}_${file.fileName}",
        url = file.downloadUrl,
        bytes = file.bytes,
        description = "From ${file.repoId} on Hugging Face",
        userAdded = true,
        kind = kindOf(file.repoId, file.fileName)
    )

    /**
     * Guess what a model is for from its name.
     *
     * Embedders come from a handful of well-known families, and getting this
     * wrong is recoverable — the model just appears in the other list — so a
     * name check beats downloading the file to read its metadata.
     */
    private fun kindOf(repoId: String, fileName: String): ModelKind {
        val haystack = "$repoId $fileName".lowercase()
        return if (EMBEDDING_HINTS.any { it in haystack }) ModelKind.EMBEDDING
        else ModelKind.GENERATION
    }

    /** An IOException already carries a readable cause; anything else gets a fallback. */
    private fun readableError(cause: Throwable): String = when (cause) {
        is IOException -> cause.message ?: "Download failed"
        is kotlinx.coroutines.CancellationException -> "Download cancelled"
        else -> cause.message ?: "Download failed"
    }

    /** Get available device RAM in bytes. */
    private fun getDeviceRamBytes(application: Application): Long {
        return Runtime.getRuntime().maxMemory()
    }

    /**
     * Compute recommendation tier for a model based on device capabilities.
     * 
     * Factors:
     * - Too Large: model bytes > 80% of available RAM
     * - Recommended: model is in suggestions and marked as recommended
     * - Compatible: model fits in available RAM with comfortable margin
     * - Slow: model is very large (>1GB) but fits
     */
    private fun computeRecommendationTier(file: HuggingFaceFile, deviceRam: Long): RecommendationTier {
        // Check if model fits
        val maxSafeSize = (deviceRam * 0.8).toLong()  // 80% of available RAM
        if (file.bytes > maxSafeSize) return RecommendationTier.TOO_LARGE
        
        // Check if model is suggested and recommended
        val isRecommended = _state.value.suggestions.any { 
            it.file.repoId == file.repoId && 
            it.file.fileName == file.fileName && 
            it.recommended
        }
        if (isRecommended) return RecommendationTier.RECOMMENDED
        
        // Check if it'''s a large model that might be slow
        if (file.bytes > 1_000_000_000L) return RecommendationTier.SLOW
        
        // Otherwise compatible
        return RecommendationTier.COMPATIBLE
    }
    
    /** Compute recommendations for all displayed files and update state. */
    private fun updateFileRecommendations(files: List<HuggingFaceFile>) {
        if (_state.value.deviceRamBytes == 0L) return
        val recommendations = files.associate { file ->
            file.fileName to computeRecommendationTier(file, _state.value.deviceRamBytes)
        }
        _state.update { it.copy(fileRecommendations = recommendations) }
    }
}

/** Name fragments that mark a repository as an embedding model. */
private val EMBEDDING_HINTS = listOf(
    "embed", "bge", "gte-", "e5-", "minilm", "sentence-transformers",
    "nomic-embed", "mxbai", "jina-embed", "stella"
)

/**
 * The formats that can run on the selected hardware.
 *
 * GGUF reaches CPU and proven Vulkan/OpenCL GPU paths through llama.cpp; TFLite
 * reaches NNAPI and GPU delegates. A GPU filter therefore includes both formats,
 * while NPU remains TFLite-only.
 */
private fun Set<Accelerator>.formats(): Set<ModelFormat> = when {
    isEmpty() -> ModelFormat.entries.toSet()
    else -> flatMapTo(mutableSetOf()) { tag ->
        when (tag) {
            Accelerator.CPU -> setOf(ModelFormat.GGUF)
            Accelerator.NPU -> setOf(ModelFormat.TFLITE)
            Accelerator.GPU -> setOf(ModelFormat.GGUF, ModelFormat.TFLITE)
        }
    }
}
