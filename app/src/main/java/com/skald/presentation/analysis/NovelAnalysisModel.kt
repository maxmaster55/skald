/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.analysis

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.domain.model.analysis.AnalysisProgress
import com.skald.domain.repository.AnalysisRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * A view model with one job: report and control the analysis of a single book.
 *
 * It exists so that the book info screen — which knows nothing about the pipeline
 * — can show progress and offer a retry without any of that logic ending up in a
 * composable.
 */
@HiltViewModel
class NovelAnalysisModel @Inject constructor(
    private val analysisRepository: AnalysisRepository
) : ViewModel() {

    private val _progress = MutableStateFlow<AnalysisProgress?>(null)
    val progress = _progress.asStateFlow()

    /**
     * False until the first value arrives from storage.
     *
     * Without it, `progress == null` is ambiguous — it means both "this book has
     * never been analysed" and "we have not looked yet" — and the UI rendered the
     * second as the first, flashing "Not analysed yet" over a book that was
     * finished before the query came back.
     */
    private val _loaded = MutableStateFlow(false)
    val loaded = _loaded.asStateFlow()

    private var bookId: Int = -1

    /**
     * The collector running for the current [bookId]. The ViewModel is scoped to
     * the activity, so it is shared by every book info screen; switching books
     * must therefore stop the previous book's collector or its live progress
     * keeps flowing into whatever screen is open — which is why every novel used
     * to show the same bar, and why stopping the bar on one book cancelled the
     * wrong one.
     */
    private var progressJob: Job? = null

    fun init(bookId: Int) {
        if (this.bookId == bookId) return
        this.bookId = bookId
        progressJob?.cancel()
        // Drop the previous book's state so its bar is not shown for a frame
        // while the new book's row is loading.
        _progress.value = null
        _loaded.value = false
        progressJob = viewModelScope.launch(Dispatchers.Default) {
            analysisRepository.observeProgress(bookId).collectLatest {
                _progress.value = it
                _loaded.value = true
            }
        }
    }

    fun analyse(force: Boolean = false) {
        if (bookId == -1) return
        analysisRepository.requestAnalysis(bookId, force)
    }

    fun cancel() {
        if (bookId == -1) return
        analysisRepository.cancelAnalysis(bookId)
    }

    /**
     * Re-run just the online lookup for this book.
     *
     * The stage only fills gaps and only runs during a full analysis, so a book
     * analysed before the feature existed — or that had no match at the time —
     * has no way to pick up a cover or blurb later. This gives it one without
     * re-reading the whole novel.
     */
    fun fetchDetails() {
        if (bookId == -1) return
        analysisRepository.refetchMetadata(bookId)
    }
}
