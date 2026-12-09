/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.model_browser

import androidx.compose.runtime.Immutable
import com.skald.data.models.HuggingFaceFile
import com.skald.data.models.HuggingFaceRepo

/** The Hub search. Every search ends in exactly one of these. See docs/state-machines.md. */
@Immutable
sealed interface RepoSearch {
    /** Nothing asked yet: the curated suggestions carry the page. */
    data object Idle : RepoSearch
    data object Searching : RepoSearch
    data class Results(val repos: List<HuggingFaceRepo>) : RepoSearch
    data object Empty : RepoSearch
    data class Failed(val message: String) : RepoSearch
}

/** The GGUF files of one opened repository, or none opened. */
@Immutable
sealed interface RepoFiles {
    data object Closed : RepoFiles
    data class Loading(val repo: HuggingFaceRepo) : RepoFiles
    data class Listed(val repo: HuggingFaceRepo, val files: List<HuggingFaceFile>) : RepoFiles
    data class Failed(val repo: HuggingFaceRepo, val message: String) : RepoFiles
}

val RepoFiles.repo: HuggingFaceRepo?
    get() = when (this) {
        RepoFiles.Closed -> null
        is RepoFiles.Loading -> repo
        is RepoFiles.Listed -> repo
        is RepoFiles.Failed -> repo
    }

sealed interface SearchEvent {
    data object Start : SearchEvent
    data class Loaded(val repos: List<HuggingFaceRepo>) : SearchEvent
    data class Failed(val message: String) : SearchEvent
}

sealed interface FilesEvent {
    data class Open(val repo: HuggingFaceRepo) : FilesEvent
    data class Loaded(val repo: HuggingFaceRepo, val files: List<HuggingFaceFile>) : FilesEvent
    data class Failed(val repo: HuggingFaceRepo, val message: String) : FilesEvent
    data object Close : FilesEvent
}

object ModelBrowserMachine {
    fun reduce(search: RepoSearch, event: SearchEvent): RepoSearch = when (event) {
        SearchEvent.Start -> RepoSearch.Searching
        // A late answer for a search that was superseded is dropped.
        is SearchEvent.Loaded -> when {
            search !is RepoSearch.Searching -> search
            event.repos.isEmpty() -> RepoSearch.Empty
            else -> RepoSearch.Results(event.repos)
        }
        is SearchEvent.Failed -> if (search is RepoSearch.Searching) RepoSearch.Failed(event.message) else search
    }

    fun reduce(files: RepoFiles, event: FilesEvent): RepoFiles = when (event) {
        is FilesEvent.Open -> RepoFiles.Loading(event.repo)
        is FilesEvent.Loaded -> if (files == RepoFiles.Loading(event.repo)) RepoFiles.Listed(event.repo, event.files) else files
        is FilesEvent.Failed -> if (files == RepoFiles.Loading(event.repo)) RepoFiles.Failed(event.repo, event.message) else files
        FilesEvent.Close -> RepoFiles.Closed
    }

}
