package com.skald.presentation.model_browser

import androidx.compose.runtime.Immutable
import com.skald.data.models.HuggingFaceFile
import com.skald.data.models.HuggingFaceRepo

/** The Hub repo search. Each state owns its own failure, apart from [RepoFiles]. */
@Immutable
sealed interface HubSearch {
    /** Repos on screen; a new search keeps the previous ones until it lands. */
    val repos: List<HuggingFaceRepo>

    data object NotSearched : HubSearch {
        override val repos: List<HuggingFaceRepo> get() = emptyList()
    }
    data class Searching(override val repos: List<HuggingFaceRepo>) : HubSearch
    data class Results(override val repos: List<HuggingFaceRepo>) : HubSearch
    data class Failed(override val repos: List<HuggingFaceRepo>, val message: String) : HubSearch

    sealed interface Event {
        data object Start : Event
        data class Found(val repos: List<HuggingFaceRepo>) : Event
        data class Fail(val message: String) : Event
    }

    /** The next state, or null when [event] is not allowed in this one. */
    fun on(event: Event): HubSearch? = when (event) {
        Event.Start -> Searching(repos)
        is Event.Found -> if (this is Searching) Results(event.repos) else null
        is Event.Fail -> if (this is Searching) Failed(repos, event.message) else null
    }
}

/** The file list of one opened repo. */
@Immutable
sealed interface RepoFiles {
    data object Closed : RepoFiles

    sealed interface Open : RepoFiles {
        val repo: HuggingFaceRepo
    }
    data class Loading(override val repo: HuggingFaceRepo) : Open
    data class Loaded(override val repo: HuggingFaceRepo, val files: List<HuggingFaceFile>) : Open
    data class Failed(override val repo: HuggingFaceRepo, val message: String) : Open

    sealed interface Event {
        data class Open(val repo: HuggingFaceRepo) : Event
        data class Listed(val repo: HuggingFaceRepo, val files: List<HuggingFaceFile>) : Event
        data class Fail(val repo: HuggingFaceRepo, val message: String) : Event
        data object Close : Event
    }

    /** The next state, or null when [event] is not allowed in this one (e.g. a late listing of another repo). */
    fun on(event: Event): RepoFiles? = when (event) {
        is Event.Open -> Loading(event.repo)
        is Event.Listed -> if (this is Loading && repo.id == event.repo.id) Loaded(repo, event.files) else null
        is Event.Fail -> if (this is Loading && repo.id == event.repo.id) Failed(repo, event.message) else null
        Event.Close -> Closed
    }
}
