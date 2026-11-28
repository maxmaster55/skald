/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.online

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

data class OnlineSearchState(
    val query: String = "",
    val results: List<OnlineBook> = emptyList(),
    val searching: Boolean = false,
    /** Catalogs this search covered. */
    val scopeSize: Int = 0,
    /** The user has switched online results into the shelf search. */
    val enabled: Boolean = false,
    /** The sweep covers every catalog rather than the pinned set. */
    val allSources: Boolean = false,
    /** Every catalog answered with nothing, or failed. */
    val empty: Boolean = false
)

/**
 * The shelf search, asked of the online catalogs.
 *
 * Its own model rather than more state threaded through the library: the
 * library screen passes every field down four composables by hand, and this
 * needs nothing from it but the query string. Kept off by default — searching
 * your own shelf is instant and offline, and nobody should start paying network
 * latency for typing in their library without asking for it.
 */
@HiltViewModel
class OnlineSearchModel @Inject constructor(
    private val repository: OnlineSourceRepository,
    private val settingsManager: SettingsManager
) : ViewModel() {

    private val _state = MutableStateFlow(OnlineSearchState())
    val state = _state.asStateFlow()

    private var searchJob: Job? = null

    /**
     * [force] is used only after the local shelf returned no matches. At that
     * point an online lookup is an answer to the user's search, not an
     * unexpected network request while they type.
     */
    fun onQuery(raw: String, force: Boolean = false) {
        val query = raw.trim()
        val enabled = force || settingsManager.librarySearchOnline.lastValue
        val all = settingsManager.librarySearchAllSources.lastValue
        // The all/pinned toggle changes the scope, so it must re-run the search
        // even when the query text and the enabled flag are unchanged.
        if (query == _state.value.query && enabled == _state.value.enabled &&
            all == _state.value.allSources
        ) return

        searchJob?.cancel()
        _state.update {
            it.copy(query = query, enabled = enabled, allSources = all, empty = false)
        }
        if (!enabled || query.isBlank()) {
            _state.update { it.copy(results = emptyList(), searching = false, scopeSize = 0) }
            return
        }

        val scope = scope(all)
        if (scope.isEmpty()) return
        _state.update { it.copy(searching = true, scopeSize = scope.size, results = emptyList()) }
        searchJob = viewModelScope.launch(Dispatchers.IO) {
            delay(DEBOUNCE_MS)
            val hits = repository.searchAcross(scope, query).firstOrNull()?.getOrNull().orEmpty()
            // A newer query may have overtaken this one in flight; its answer
            // must not land on top of the fresher one.
            if (_state.value.query != query) return@launch
            _state.update {
                it.copy(
                    results = hits.take(RESULT_CAP),
                    searching = false,
                    empty = hits.isEmpty()
                )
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
