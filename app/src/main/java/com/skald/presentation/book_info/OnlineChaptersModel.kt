/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.book_info

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.download.ChapterDownloadService
import com.skald.data.download.ChapterDownloader
import com.skald.data.local.dto.OnlineChapterEntity
import com.skald.data.local.room.BookDatabase
import com.skald.core.ui.UIText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OnlineChaptersState(
    /** Every chapter of this book, downloaded or not; empty for ordinary files. */
    val chapters: List<OnlineChapterEntity> = emptyList(),
    /** Position currently being fetched, if any. */
    val busy: Int? = null,
    /** A batch download is running in [ChapterDownloadService] for this book. */
    val downloading: Boolean = false,
    /** The link to the source: fresh, re-asking, failed or switched off. */
    val catalog: CatalogPhase = CatalogPhase.Idle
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
 *
 * The actual fetching happens in [ChapterDownloadService], not here: a batch of
 * a thousand chapters is minutes of network time, which a plain
 * `viewModelScope` coroutine does not survive the user backing out of this
 * screen. This view model only starts that service and mirrors its progress
 * back, the same split [com.skald.presentation.audiobook.AudiobookModel] uses.
 */
@HiltViewModel
class OnlineChaptersModel @Inject constructor(
    private val application: Application,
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
            // The catalog otherwise only grows when the user finds the refresh
            // icon: fetch it once up front so opening this tab is enough to see
            // the whole book, not just whatever chapter happened to be shelved.
            // A no-op for a book with no online link, same as a manual refresh.
            refresh()
            combine(
                database.onlineChapterDao.observeForBookId(bookId),
                ChapterDownloadService.active
            ) { rows, active ->
                val forThisBook = active?.takeIf { it.bookId == bookId }
                rows to forThisBook
            }.collect { (rows, active) ->
                _state.update {
                    it.copy(
                        chapters = rows,
                        busy = active?.currentPosition,
                        downloading = active != null
                    )
                }
            }
        }
    }

    fun download(position: Int) = download(listOf(position))

    fun downloadMissing() = download(_state.value.missing)

    private fun download(positions: List<Int>) {
        if (positions.isEmpty() || _state.value.downloading) return
        ChapterDownloadService.download(application, bookId, positions)
    }

    /** Stop whatever batch is currently downloading this book. */
    fun cancelDownload() = ChapterDownloadService.cancel(application, bookId)

    /** Re-asks the source for chapters published since the last check. */
    fun refresh() {
        viewModelScope.launch(Dispatchers.Default) {
            // A book with no online link has no source to ask.
            val book = downloader.onlineBookFor(bookId) ?: return@launch
            val event = CatalogEvent.Refresh(downloader.sourceName(book), downloader.sourceEnabled(book))
            if (dispatch(event).isEmpty()) return@launch
            val result = downloader.refreshChecked(book)
            dispatch(
                result.fold(
                    onSuccess = { CatalogEvent.Refreshed },
                    onFailure = { CatalogEvent.RefreshFailed(UIText.StringValue(it.message ?: it.javaClass.simpleName)) }
                )
            )
        }
    }

    /** "Not now" on the source notice. */
    fun dismissNotice() {
        dispatch(CatalogEvent.Dismiss)
    }

    /** Steps the catalog machine; returns the effects it asked for. */
    private fun dispatch(event: CatalogEvent): List<CatalogEffect> {
        var effects: List<CatalogEffect> = emptyList()
        _state.update {
            val t = CatalogMachine.reduce(it.catalog, event)
            effects = t.effects
            it.copy(catalog = t.state)
        }
        return effects
    }
}
