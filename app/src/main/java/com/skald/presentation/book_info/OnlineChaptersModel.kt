/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.book_info

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.download.ChapterDownloader
import com.skald.data.local.dto.OnlineChapterEntity
import com.skald.data.local.room.BookDatabase
import com.skald.presentation.library.LibraryScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OnlineChaptersState(
    /** Every chapter of this book, downloaded or not; empty for ordinary files. */
    val chapters: List<OnlineChapterEntity> = emptyList(),
    /** Position currently being fetched, if any. */
    val busy: Int? = null,
    /** Asking the source for chapters published since the last check. */
    val refreshing: Boolean = false
) {
    val downloaded: Int get() = chapters.count { it.downloaded }
    val missing: List<Int> get() = chapters.filterNot { it.downloaded }.map { it.position }
}

/**
 * The chapter list of a shelved online book.
 *
 * A web novel keeps publishing after you shelve it, so the library entry has to
 * show what is still out there and not only what happens to be on disk — the
 * alternative is hunting the book down in the catalog again to get chapter 21.
 * Deliberately its own small model, the way the analysis card next to it is:
 * the book-info screen threads every prop through three signatures, and this
 * needs none of them beyond the id.
 */
@HiltViewModel
class OnlineChaptersModel @Inject constructor(
    private val downloader: ChapterDownloader,
    private val database: BookDatabase
) : ViewModel() {

    private val _state = MutableStateFlow(OnlineChaptersState())
    val state = _state.asStateFlow()

    private var observeJob: Job? = null
    private var bookId: Int = -1

    /**
     * Observed rather than read once: a download started here — or from the
     * catalog screen while this list is open — ticks over on its own, which is
     * the point of the chapters living in the database.
     */
    fun init(bookId: Int) {
        if (this.bookId == bookId && observeJob?.isActive == true) return
        this.bookId = bookId
        observeJob?.cancel()
        observeJob = viewModelScope.launch(Dispatchers.Default) {
            downloader.linkExisting(bookId)
            database.onlineChapterDao.observeForBookId(bookId).collect { rows ->
                _state.update { it.copy(chapters = rows) }
            }
        }
    }

    fun download(position: Int) = download(listOf(position))

    fun downloadMissing() = download(_state.value.missing)

    private fun download(positions: List<Int>) {
        if (positions.isEmpty() || _state.value.busy != null) return
        // Claimed before launching: the callback that normally sets this runs
        // inside the coroutine, so two quick taps would both pass the guard and
        // start two downloads writing the same book.
        _state.update { it.copy(busy = positions.first()) }
        viewModelScope.launch(Dispatchers.Default) {
            val online = downloader.onlineBookFor(bookId) ?: return@launch
            downloader.download(
                book = online,
                positions = positions,
                // A batch skips what it cannot fetch; a single tap reports it
                // by simply leaving that chapter unticked.
                skipFailures = positions.size > 1,
                onChapter = { at -> _state.update { it.copy(busy = at) } }
            )
            _state.update { it.copy(busy = null) }
            LibraryScreen.refreshListChannel.trySend(0)
        }
    }

    /** Re-asks the source for chapters published since the last check. */
    fun refresh() {
        if (_state.value.refreshing) return
        viewModelScope.launch(Dispatchers.Default) {
            _state.update { it.copy(refreshing = true) }
            downloader.onlineBookFor(bookId)?.let { downloader.refresh(it) }
            _state.update { it.copy(refreshing = false) }
        }
    }
}
