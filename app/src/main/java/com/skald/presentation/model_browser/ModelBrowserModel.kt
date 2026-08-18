/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.model_browser

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.models.CustomModelStore
import com.skald.data.models.HuggingFaceCatalog
import com.skald.data.models.HuggingFaceFile
import com.skald.data.models.HuggingFaceRepo
import com.skald.data.models.LlmModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class ModelBrowserState(
    val query: String = "",
    val repos: List<HuggingFaceRepo> = emptyList(),
    val searching: Boolean = false,
    val searched: Boolean = false,
    val error: String? = null,

    /** The repo whose files are open, if any. */
    val openRepo: HuggingFaceRepo? = null,
    val files: List<HuggingFaceFile> = emptyList(),
    val loadingFiles: Boolean = false,

    val added: List<LlmModel> = emptyList()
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
    private val store: CustomModelStore
) : ViewModel() {

    private val _state = MutableStateFlow(ModelBrowserState())
    val state = _state.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.Default) {
            store.models.collectLatest { models -> _state.update { it.copy(added = models) } }
        }
    }

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
    }

    fun search() {
        val query = _state.value.query.trim()
        if (query.isBlank()) return

        searchJob?.cancel()
        _state.update { it.copy(searching = true, error = null, openRepo = null) }
        searchJob = viewModelScope.launch(Dispatchers.Default) {
            catalog.search(query)
                .onSuccess { repos ->
                    _state.update {
                        it.copy(repos = repos, searching = false, searched = true, error = null)
                    }
                }
                .onFailure { failure ->
                    _state.update {
                        it.copy(
                            searching = false,
                            searched = true,
                            error = failure.message ?: "Search failed"
                        )
                    }
                }
        }
    }

    fun openRepo(repo: HuggingFaceRepo) {
        _state.update { it.copy(openRepo = repo, files = emptyList(), loadingFiles = true) }
        viewModelScope.launch(Dispatchers.Default) {
            catalog.ggufFiles(repo.id)
                .onSuccess { files ->
                    _state.update { it.copy(files = files, loadingFiles = false) }
                }
                .onFailure { failure ->
                    _state.update {
                        it.copy(
                            loadingFiles = false,
                            error = failure.message ?: "Could not list files"
                        )
                    }
                }
        }
    }

    fun closeRepo() = _state.update { it.copy(openRepo = null, files = emptyList()) }

    /** Adds the model to the picker and hands back the descriptor to download. */
    fun add(file: HuggingFaceFile, onAdded: (LlmModel) -> Unit) {
        val model = LlmModel(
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
            userAdded = true
        )
        viewModelScope.launch(Dispatchers.Default) {
            store.add(model)
            onAdded(model)
        }
    }

    fun remove(model: LlmModel) = viewModelScope.launch(Dispatchers.Default) {
        store.remove(model.id)
    }
}
