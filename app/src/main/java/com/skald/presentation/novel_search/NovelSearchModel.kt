/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.novel_search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.search.NovelRagService
import com.skald.data.search.NovelSearchEngine
import com.skald.domain.model.analysis.EntityType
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
 * Drives the novel search screen: retrieval as you type, and an answer only when
 * asked for.
 *
 * The split is deliberate. Retrieval is cheap and runs on every keystroke;
 * generation costs several seconds of on-device inference and a noticeable amount
 * of battery, so it happens when the user presses "Ask AI" and not before. Both
 * halves run on background dispatchers — a vector scan of a long novel is not
 * something the frame clock should ever see.
 */
@HiltViewModel
class NovelSearchModel @Inject constructor(
    private val searchEngine: NovelSearchEngine,
    private val ragService: NovelRagService,
    private val analysisRepository: AnalysisRepository,
    private val getBookUseCase: GetBookUseCase
) : ViewModel() {

    private val _state = MutableStateFlow(NovelSearchState())
    val state = _state.asStateFlow()

    private val queries = MutableStateFlow("")
    private var searchJob: Job? = null
    private var askJob: Job? = null

    /**
     * Everything [init] started for the previous book. The ViewModel is scoped to
     * the activity, so it is shared by every search screen; without cancelling
     * here the previous book's collectors keep writing into this screen — the
     * wrong book's progress and search results.
     */
    private var initJob: Job? = null

    @OptIn(FlowPreview::class)
    fun init(bookId: Int) {
        initJob?.cancel()
        searchJob?.cancel()
        askJob?.cancel()
        _state.value = NovelSearchState()
        queries.value = ""
        initJob = viewModelScope.launch(Dispatchers.Default) {
            coroutineScope {
                launch {
                    val book = getBookUseCase(bookId) ?: return@launch
                    _state.update {
                        it.copy(
                            book = book,
                            canAsk = ragService.isAvailable(),
                            semanticModelInstalled = analysisRepository.isSemanticSearchModelInstalled()
                        )
                    }
                }

                launch {
                    analysisRepository.observeProgress(bookId).collectLatest { progress ->
                        _state.update { it.copy(progress = progress) }
                        // Reloaded on each progress change so the cast fills in
                        // as character extraction runs, rather than staying
                        // empty until the screen is reopened.
                        loadCharacters(bookId)
                    }
                }

                launch {
                    queries.debounce(SEARCH_DEBOUNCE_MS).collectLatest { query -> search(bookId, query) }
                }
            }
        }
    }

    fun onEvent(event: NovelSearchEvent) {
        when (event) {
            is NovelSearchEvent.OnQueryChange -> {
                _state.update {
                    it.copy(query = event.query, searching = event.query.isNotBlank())
                }
                queries.value = event.query
            }

            is NovelSearchEvent.OnFilterChange -> {
                _state.update { it.copy(filter = event.filter) }
                viewModelScope.launch(Dispatchers.Default) {
                    search(_state.value.book.id, _state.value.query)
                }
            }

            is NovelSearchEvent.OnAsk -> ask()

            is NovelSearchEvent.OnDismissAnswer -> _state.update { it.copy(answer = null) }

            is NovelSearchEvent.OnDownloadSemanticModel ->
                analysisRepository.downloadSemanticSearchModel()
        }
    }

    private suspend fun loadCharacters(bookId: Int) {
        val characters = analysisRepository.getEntities(bookId)
            .filter { it.type == EntityType.CHARACTER }
            .sortedByDescending { it.mentionCount }
        _state.update { it.copy(characters = characters) }
    }

    private fun search(bookId: Int, query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            _state.update { it.copy(results = emptyList(), searching = false) }
            return
        }

        searchJob = viewModelScope.launch(Dispatchers.Default) {
            val results = searchEngine.search(
                bookId = bookId,
                query = query,
                filter = _state.value.filter
            )
            _state.update { it.copy(results = results, searching = false) }
        }
    }

    private fun ask() {
        val question = _state.value.query.trim()
        if (question.isBlank()) return

        askJob?.cancel()
        _state.update { it.copy(answering = true) }
        askJob = viewModelScope.launch(Dispatchers.Default) {
            val answer = try {
                ragService.ask(
                    bookId = _state.value.book.id,
                    bookTitle = _state.value.book.title,
                    question = question
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // A newer ask() cancelled this one and owns `answering` now.
                throw cancelled
            } catch (failure: Exception) {
                // Without this the coroutine died with the exception: a crash,
                // or `answering` stuck true with a spinner that never ends.
                com.skald.core.log.logE("NovelSearch", "ask failed: ${failure.message}")
                com.skald.domain.model.analysis.RagAnswer(
                    question = question,
                    answer = "Something went wrong while answering. Please try again.",
                    answered = false
                )
            }
            _state.update { it.copy(answer = answer, answering = false) }
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
    }
}
