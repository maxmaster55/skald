/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.online

import com.skald.presentation.core.Transition
import com.skald.presentation.core.stay
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.data.settings.SettingsManager
import com.skald.data.source.PinnedSources
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.repository.OnlineSourceRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Catalog hits kept for one shelf search; the online screen is one tap away for the rest. */
private const val RESULT_CAP = 24

/** Typing settles before 170 sites are asked anything. */
private const val DEBOUNCE_MS = 450L

/** Where the shelf's online sweep is; see [OnlineSearchMachine]. */
sealed interface OnlineSearchPhase {
    /** Online results are switched off, or there is no query. */
    data object Off : OnlineSearchPhase
    data class Searching(val scopeSize: Int) : OnlineSearchPhase
    data class Results(val hits: List<OnlineBook>, val scopeSize: Int) : OnlineSearchPhase
    /** Every catalog answered with nothing, or failed. */
    data class Empty(val scopeSize: Int) : OnlineSearchPhase
}

data class OnlineSearchState(
    val query: String = "",
    /** The user has switched online results into the shelf search. */
    val enabled: Boolean = false,
    /** The sweep covers every catalog rather than the pinned set. */
    val allSources: Boolean = false,
    val phase: OnlineSearchPhase = OnlineSearchPhase.Off
) {
    val results: List<OnlineBook> get() = (phase as? OnlineSearchPhase.Results)?.hits.orEmpty()
    val searching: Boolean get() = phase is OnlineSearchPhase.Searching
    val empty: Boolean get() = phase is OnlineSearchPhase.Empty
    /** Catalogs this search covered. */
    val scopeSize: Int get() = when (val p = phase) {
        OnlineSearchPhase.Off -> 0
        is OnlineSearchPhase.Searching -> p.scopeSize
        is OnlineSearchPhase.Results -> p.scopeSize
        is OnlineSearchPhase.Empty -> p.scopeSize
    }
}

sealed interface OnlineSearchEvent {
    /** The shelf query or the online settings changed; [scope] is the catalogs to ask. */
    data class QueryChanged(
        val query: String,
        val enabled: Boolean,
        val allSources: Boolean,
        val scope: List<String>
    ) : OnlineSearchEvent
    data class Answered(val query: String, val hits: List<OnlineBook>) : OnlineSearchEvent
}

sealed interface OnlineSearchEffect {
    /** Cancel any sweep in flight. */
    data object Cancel : OnlineSearchEffect
    /** Cancel any sweep in flight, then ask [scope] for [query] after the debounce. */
    data class Search(val query: String, val scope: List<String>) : OnlineSearchEffect
}

object OnlineSearchMachine {
    fun reduce(
        state: OnlineSearchState,
        event: OnlineSearchEvent
    ): Transition<OnlineSearchState, OnlineSearchEffect> = when (event) {
        is OnlineSearchEvent.QueryChanged -> {
            val query = event.query.trim()
            when {
                query == state.query && event.enabled == state.enabled -> state.stay()
                !event.enabled || query.isBlank() || event.scope.isEmpty() -> Transition(
                    OnlineSearchState(query, event.enabled, event.allSources, OnlineSearchPhase.Off),
                    listOf(OnlineSearchEffect.Cancel)
                )
                else -> Transition(
                    OnlineSearchState(
                        query, event.enabled, event.allSources,
                        OnlineSearchPhase.Searching(event.scope.size)
                    ),
                    listOf(OnlineSearchEffect.Search(query, event.scope))
                )
            }
        }
        // A newer query may have overtaken this one in flight; its answer
        // must not land on top of the fresher one.
        is OnlineSearchEvent.Answered -> {
            val searching = state.phase as? OnlineSearchPhase.Searching
            if (searching == null || event.query != state.query) {
                state.stay()
            } else {
                val phase = if (event.hits.isEmpty()) OnlineSearchPhase.Empty(searching.scopeSize)
                else OnlineSearchPhase.Results(event.hits.take(RESULT_CAP), searching.scopeSize)
                Transition(state.copy(phase = phase))
            }
        }
    }
}

@HiltViewModel
class OnlineSearchModel @Inject constructor(
    private val repository: OnlineSourceRepository,
    private val settingsManager: SettingsManager
) : ViewModel() {

    private val _state = MutableStateFlow(OnlineSearchState())
    val state = _state.asStateFlow()

    private var searchJob: Job? = null

    fun onQuery(raw: String) {
        val all = settingsManager.librarySearchAllSources.lastValue
        onEvent(
            OnlineSearchEvent.QueryChanged(
                query = raw,
                enabled = settingsManager.librarySearchOnline.lastValue,
                allSources = all,
                scope = scope(all)
            )
        )
    }

    private fun onEvent(event: OnlineSearchEvent) {
        var effects: List<OnlineSearchEffect> = emptyList()
        _state.update { current ->
            OnlineSearchMachine.reduce(current, event).also { effects = it.effects }.state
        }
        effects.forEach { effect ->
            when (effect) {
                OnlineSearchEffect.Cancel -> searchJob?.cancel()
                is OnlineSearchEffect.Search -> {
                    searchJob?.cancel()
                    searchJob = viewModelScope.launch(Dispatchers.IO) {
                        delay(DEBOUNCE_MS)
                        val hits = repository.searchAcross(effect.scope, effect.query)
                            .firstOrNull()?.getOrNull().orEmpty()
                        onEvent(OnlineSearchEvent.Answered(effect.query, hits))
                    }
                }
            }
        }
    }
    /**
     * Catalogs the search covers: all of them when the user asked for that,
     * otherwise the pinned set, otherwise the selected catalog.
     */
    private fun scope(all: Boolean): List<String> {
        if (all) return repository.sources
        val pinned = PinnedSources.decode(settingsManager.pinnedSources.lastValue)
        if (pinned.isNotEmpty()) return pinned.toList()
        val selected = settingsManager.onlineSource.lastValue
        return if (selected.isNotBlank()) listOf(selected) else repository.sources.take(1)
    }
}
