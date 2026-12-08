/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.chapters

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.download.ChapterDownloader
import com.skald.data.search.NovelSearchEngine
import com.skald.domain.model.analysis.BookChapter
import com.skald.domain.model.analysis.SearchFilter
import com.skald.domain.model.analysis.SearchResultType
import com.skald.domain.repository.AnalysisRepository
import com.skald.domain.use_case.book.GetBookUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Backs the chapter list, and does the searching for it.
 *
 * The screen never calls the search engine or the database — it emits a query and
 * renders a list. Search itself is debounced and runs off the main thread, which
 * matters here because a query goes through both keyword matching and a vector
 * scan of the whole book.
 */
@HiltViewModel
class ChaptersModel @Inject constructor(
    private val analysisRepository: AnalysisRepository,
    private val getBookUseCase: GetBookUseCase,
    private val searchEngine: NovelSearchEngine,
    private val chapterDownloader: ChapterDownloader
) : ViewModel() {

    private val _state = MutableStateFlow(ChaptersState())
    val state = _state.asStateFlow()

    private val queries = MutableStateFlow("")
    private var searchJob: Job? = null
    private var allChapters: List<BookChapter> = emptyList()

    /**
     * Everything [init] started for the previous book. The ViewModel is scoped to
     * the activity, so it is shared by every chapters screen; without cancelling
     * here the previous book's collectors keep writing into this screen — the
     * wrong book's chapters, progress and search results.
     */
    private var initJob: Job? = null

    @OptIn(FlowPreview::class)
    fun init(bookId: Int) {
        initJob?.cancel()
        searchJob?.cancel()
        _state.value = ChaptersState()
        queries.value = ""
        initJob = viewModelScope.launch(Dispatchers.Default) {
            coroutineScope {
                launch {
                    val book = getBookUseCase(bookId) ?: return@launch
                    _state.update { it.copy(book = book) }
                }

                launch {
                    analysisRepository.observeChapters(bookId).collectLatest { chapters ->
                        allChapters = chapters
                        val query = _state.value.query
                        val transition = ChaptersMachine.reduce(
                            _state.value.phase,
                            ChaptersLoadEvent.ChaptersArrived(chapters.size, query)
                        )
                        _state.update {
                            if (query.isBlank()) {
                                it.copy(chapters = chapters.map(::toItem), phase = transition.state)
                            } else {
                                it.copy(phase = transition.state)
                            }
                        }
                        transition.effects.forEach { effect ->
                            when (effect) {
                                is ChaptersLoadEffect.RunSearch -> runSearch(bookId, effect.query)
                            }
                        }
                    }
                }

                launch {
                    analysisRepository.observeProgress(bookId).collectLatest { progress ->
                        _state.update { it.copy(analysis = AnalysisStatus.Loaded(progress)) }
                    }
                }

                launch {
                    // Debounced so a query is not re-run on every keystroke; each
                    // run touches every stored vector for the book.
                    queries.debounce(SEARCH_DEBOUNCE_MS).collectLatest { query ->
                        runSearch(bookId, query)
                    }
                }

                launch {
                    // linkExisting is the same lazy link OnlineChaptersModel
                    // creates — done here too so the Catalog tab shows up on
                    // the very first visit, not only after something else has
                    // already opened it once.
                    chapterDownloader.linkExisting(bookId)
                    val hasOnlineSource = chapterDownloader.onlineBookFor(bookId) != null
                    _state.update { it.copy(hasOnlineSource = hasOnlineSource) }
                }
            }
        }
    }

    fun onEvent(event: ChaptersEvent) {
        when (event) {
            is ChaptersEvent.OnSearch -> {
                _state.update {
                    it.copy(
                        query = event.query,
                        phase = ChaptersMachine.reduce(it.phase, ChaptersLoadEvent.QueryChanged(event.query)).state
                    )
                }
                queries.value = event.query
            }

            is ChaptersEvent.OnAnalyse -> {
                analysisRepository.requestAnalysis(_state.value.book.id, force = true)
            }

            is ChaptersEvent.OnResume -> {
                // Continue a stopped run from where it left off; force would
                // throw away every stage that already finished.
                analysisRepository.requestAnalysis(_state.value.book.id, force = false)
            }

            is ChaptersEvent.OnCancelAnalysis ->
                analysisRepository.cancelAnalysis(_state.value.book.id)
        }
    }

    private suspend fun runSearch(bookId: Int, query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            _state.update {
                it.copy(
                    chapters = allChapters.map(::toItem),
                    phase = ChaptersMachine.reduce(
                        it.phase,
                        ChaptersLoadEvent.SearchFinished(allChapters.size)
                    ).state
                )
            }
            return
        }

        searchJob = viewModelScope.launch(Dispatchers.Default) {
            val results = searchEngine.search(
                bookId = bookId,
                query = query,
                filter = SearchFilter.CHAPTERS,
                limit = 60
            ).filter { it.type == SearchResultType.CHAPTER }

            val byIndex = allChapters.associateBy { it.index }
            val matched = results.mapNotNull { result ->
                val chapter = byIndex[result.chapterIndex] ?: return@mapNotNull null
                toItem(chapter).copy(
                    matchSnippet = result.snippet.takeIf { it.isNotBlank() },
                    semanticMatch = result.semantic
                )
            }

            // Titles are matched here as well as in the engine so that a chapter
            // list still searches usefully before the book has been indexed.
            val titleOnly = allChapters
                .filter { it.title.contains(query, ignoreCase = true) }
                .filterNot { chapter -> matched.any { it.chapter.index == chapter.index } }
                .map(::toItem)

            val found = matched + titleOnly
            _state.update {
                it.copy(
                    chapters = found,
                    phase = ChaptersMachine.reduce(it.phase, ChaptersLoadEvent.SearchFinished(found.size)).state
                )
            }
        }
    }

    /**
     * Reading progress per chapter, derived from where the reader left off.
     *
     * The reader tracks one scroll position for the whole book, so a chapter is
     * finished if the position is past its end, unstarted if before its start,
     * and part-way through in between. No extra state to persist and it can never
     * disagree with the reader's own progress.
     */
    private fun toItem(chapter: BookChapter): ChapterListItem {
        val scrollIndex = _state.value.book.scrollIndex
        val progress = when {
            chapter.readerLength <= 0 -> 0f
            scrollIndex <= chapter.readerIndex -> 0f
            scrollIndex >= chapter.readerIndex + chapter.readerLength -> 1f
            else -> (scrollIndex - chapter.readerIndex).toFloat() / chapter.readerLength
        }
        return ChapterListItem(chapter = chapter, readProgress = progress.coerceIn(0f, 1f))
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 250L
    }
}
