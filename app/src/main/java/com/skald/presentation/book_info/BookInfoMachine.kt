/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.book_info

import androidx.compose.runtime.Immutable
import com.skald.data.metadata.BookCandidate
import com.skald.domain.model.file.File
import com.skald.presentation.core.Transition
import com.skald.presentation.core.stay

/**
 * Whether the novel page has its book yet. A missing book is not a state the
 * page can show: it leaves via [BookInfoLoadEffect.NavigateBack].
 */
@Immutable
sealed interface BookInfoPhase {
    data object Loading : BookInfoPhase
    data object Content : BookInfoPhase
}

/** The book's file on disk, resolved after the book itself. */
@Immutable
sealed interface FileStatus {
    data object Resolving : FileStatus

    /** [file] is null when the path no longer points at anything. */
    data class Resolved(val file: File?) : FileStatus
}

sealed interface BookInfoLoadEvent {
    data class BookLoaded(val found: Boolean) : BookInfoLoadEvent
    data object PathChanged : BookInfoLoadEvent
    data class FileResolved(val file: File?) : BookInfoLoadEvent
}

sealed interface BookInfoLoadEffect {
    data object NavigateBack : BookInfoLoadEffect
    data object ResolveFile : BookInfoLoadEffect
}

/** Screen phase plus file status: the two move together on load and on a path change. */
@Immutable
data class BookInfoLoad(
    val phase: BookInfoPhase = BookInfoPhase.Loading,
    val file: FileStatus = FileStatus.Resolving
)

object BookInfoMachine {
    fun reduce(
        load: BookInfoLoad,
        event: BookInfoLoadEvent
    ): Transition<BookInfoLoad, BookInfoLoadEffect> = when (event) {
        is BookInfoLoadEvent.BookLoaded -> if (event.found) {
            Transition(
                BookInfoLoad(BookInfoPhase.Content, FileStatus.Resolving),
                listOf(BookInfoLoadEffect.ResolveFile)
            )
        } else {
            Transition(load, listOf(BookInfoLoadEffect.NavigateBack))
        }

        BookInfoLoadEvent.PathChanged -> if (load.phase is BookInfoPhase.Content) {
            Transition(load.copy(file = FileStatus.Resolving), listOf(BookInfoLoadEffect.ResolveFile))
        } else {
            load.stay()
        }

        // A file only lands for a page that has its book; a late answer for a
        // page that was cleared meanwhile is dropped.
        is BookInfoLoadEvent.FileResolved -> if (load.phase is BookInfoPhase.Content) {
            Transition(load.copy(file = FileStatus.Resolved(event.file)))
        } else {
            load.stay()
        }
    }
}

/**
 * An online lookup offering candidates to pick from — used for both the cover
 * search and the metadata search on the novel page.
 */
@Immutable
sealed interface CandidateSearch {
    val candidates: List<BookCandidate> get() = emptyList()

    data object Idle : CandidateSearch
    data object Searching : CandidateSearch
    data class Found(override val candidates: List<BookCandidate>) : CandidateSearch

    /** The lookup returned nothing (or failed, which the sources do not distinguish). */
    data object NotFound : CandidateSearch

    /** A picked candidate is being applied; the list stays on screen. */
    data class Applying(override val candidates: List<BookCandidate>) : CandidateSearch

    /** Applying the pick failed; the list stays so another can be tried. */
    data class ApplyFailed(override val candidates: List<BookCandidate>) : CandidateSearch
}

val CandidateSearch.isBusy: Boolean
    get() = this is CandidateSearch.Searching || this is CandidateSearch.Applying

val CandidateSearch.hasFailed: Boolean
    get() = this is CandidateSearch.NotFound || this is CandidateSearch.ApplyFailed

sealed interface CandidateEvent {
    data object Start : CandidateEvent
    data class Results(val candidates: List<BookCandidate>) : CandidateEvent
    data object Apply : CandidateEvent
    data object ApplySucceeded : CandidateEvent
    data object ApplyFailed : CandidateEvent
    data object Dismiss : CandidateEvent
}

object CandidateSearchMachine {
    fun reduce(search: CandidateSearch, event: CandidateEvent): CandidateSearch = when (event) {
        CandidateEvent.Start -> CandidateSearch.Searching

        is CandidateEvent.Results -> if (search is CandidateSearch.Searching) {
            if (event.candidates.isEmpty()) {
                CandidateSearch.NotFound
            } else {
                CandidateSearch.Found(event.candidates)
            }
        } else {
            search
        }

        CandidateEvent.Apply -> when (search) {
            is CandidateSearch.Found, is CandidateSearch.ApplyFailed ->
                CandidateSearch.Applying(search.candidates)

            else -> search
        }

        CandidateEvent.ApplySucceeded -> CandidateSearch.Idle

        CandidateEvent.ApplyFailed -> if (search is CandidateSearch.Applying) {
            CandidateSearch.ApplyFailed(search.candidates)
        } else {
            search
        }

        CandidateEvent.Dismiss -> CandidateSearch.Idle
    }
}
