/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.browse

import com.skald.presentation.core.LoadEvent
import com.skald.presentation.core.LoadMachine
import com.skald.presentation.core.LoadPhase
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.skald.R
import com.skald.core.log.logE
import com.skald.core.ui.UIText
import com.skald.domain.model.file.File
import com.skald.domain.use_case.book.AddBookUseCase
import com.skald.domain.use_case.file_system.GetBookFromFileUseCase
import com.skald.domain.use_case.file_system.GetFilesUseCase
import com.skald.presentation.browse.model.NullableBook
import com.skald.presentation.browse.model.SelectableFile
import com.skald.presentation.browse.model.SelectableNullableBook
import com.skald.presentation.library.LibraryScreen
import com.skald.presentation.mascot.MascotOperation
import com.skald.presentation.mascot.MascotStatusController
import javax.inject.Inject
import kotlin.coroutines.coroutineContext

private const val TAG = "BrowseModel"

@HiltViewModel
class BrowseModel @Inject constructor(
    private val addBookUseCase: AddBookUseCase,
    private val getFilesUseCase: GetFilesUseCase,
    private val getBookFromFileUseCase: GetBookFromFileUseCase,
    private val mascotStatus: MascotStatusController
) : ViewModel() {

    private val mutex = Mutex()
    private val refreshMutex = Mutex()

    /** Set once Browse has asked for its list; until then nothing walks SAF. */
    @Volatile
    private var listRequested = false

    private val _state = MutableStateFlow(BrowseState())
    val state = _state.asStateFlow()

    private val _effects = MutableSharedFlow<BrowseEffect>()
    val effects = _effects.asSharedFlow()

    init {
        /* Observe channel - - - - - - - - - - - */
        viewModelScope.launch {
            BrowseScreen.refreshListChannel.receiveAsFlow().collectLatest {
                // Before the first Browse visit there is nothing on screen to
                // refresh; that visit runs the walk itself.
                if (!listRequested) return@collectLatest
                onEvent(
                    BrowseEvent.OnRefreshList(
                        loading = _state.value.phase is LoadPhase.Loading,
                        hideSearch = false
                    )
                )
            }
        }
        // No initial load here. This model is created with the activity on
        // every cold start, and the SAF walk competed with the Library load.
        // BrowseScreen's first composition requests the list instead.
    }

    private var refreshJob: Job? = null
    private var searchQueryChangeJob: Job? = null
    private var getAddDialogBooksJob: Job? = null

    fun onEvent(event: BrowseEvent) {
        viewModelScope.launch {
            when (event) {
                is BrowseEvent.OnRefreshList -> {
                    listRequested = true
                    refreshMutex.withLock {
                        // Never let expensive SAF directory walks overlap. Wait for
                        // the superseded scan to stop before starting its replacement.
                        refreshJob?.cancelAndJoin()
                        // Inherit the swipe chip if a swipe-refresh is being
                        // superseded, so its spinner is not silently dropped.
                        val wasRefreshing = _state.value.isRefreshing
                        refreshJob = viewModelScope.launch(Dispatchers.Default) {
                            _state.update {
                                it.copy(
                                    isRefreshing = event.showRefreshIndicator || wasRefreshing,
                                    phase = LoadMachine.reduce(it.phase, LoadEvent.Started(event.loading)).state,
                                    showSearch = if (event.hideSearch) false else it.showSearch
                                )
                            }

                            val query = _state.value.let { state ->
                                if (state.showSearch) state.searchQuery else ""
                            }

                            try {
                                val selectableFiles = getFilesUseCase(query).map { file ->
                                    ensureActive()
                                    SelectableFile(
                                        name = file.name,
                                        uri = file.uri.toUri(),
                                        path = file.path,
                                        size = file.size,
                                        lastModified = file.lastModified,
                                        isDirectory = file.isDirectory,
                                        selected = false
                                    )
                                }
                                _state.update {
                                    it.copy(
                                        files = selectableFiles,
                                        selectedItemsCount = 0,
                                        hasSelectedItems = false,
                                        phase = LoadMachine.reduce(it.phase, LoadEvent.Succeeded).state,
                                        isRefreshing = false
                                    )
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Throwable) {
                                logE(TAG, "Could not refresh files: ${error.message}")
                                // Flash the bot so the user sees the refresh
                                // failure instead of stale data with no hint.
                                mascotStatus.begin(MascotOperation.SCAN).also(mascotStatus::error)
                                // The last successful list stays in state for the
                                // retry, but the screen says the scan failed.
                                _state.update {
                                    it.copy(
                                        phase = LoadMachine.reduce(it.phase, LoadEvent.Failed(error.toString())).state,
                                        isRefreshing = false
                                    )
                                }
                            }
                        }
                    }
                }

                is BrowseEvent.OnSearchVisibility -> {
                    if (!event.show) {
                        onEvent(
                            BrowseEvent.OnRefreshList(
                                loading = false,
                                hideSearch = true
                            )
                        )
                    }

                    _state.update {
                        it.copy(
                            showSearch = event.show,
                            searchQuery = if (event.show) "" else it.searchQuery,
                            hasFocused = if (event.show) false else it.hasFocused
                        )
                    }
                }

                is BrowseEvent.OnRequestFocus -> {
                    if (!_state.value.hasFocused) {
                        _effects.emit(BrowseEffect.OnRequestFocus)
                        _state.update {
                            it.copy(
                                hasFocused = true
                            )
                        }
                    }
                }

                is BrowseEvent.OnSearchQueryChange -> {
                    _state.update {
                        it.copy(
                            searchQuery = event.query
                        )
                    }

                    searchQueryChangeJob?.cancel()
                    searchQueryChangeJob = viewModelScope.launch(Dispatchers.IO) {
                        delay(500)
                        onEvent(BrowseEvent.OnSearch)
                    }
                }

                is BrowseEvent.OnSearch -> {
                    onEvent(
                        BrowseEvent.OnRefreshList(
                            loading = false,
                            hideSearch = false
                        )
                    )
                }

                is BrowseEvent.OnClearSelectedFiles -> {
                    withContext(Dispatchers.Default) {
                        _state.update {
                            it.copy(
                                files = it.files.map { file -> file.copy(selected = false) },
                                hasSelectedItems = false
                            )
                        }
                    }
                }

                is BrowseEvent.OnSelectFiles -> {
                    withContext(Dispatchers.Default) {
                        val editedList = _state.value.files.map { file ->
                            if (event.files.any { file.path.startsWith(it.path, true) }) {
                                file.copy(
                                    selected = if (event.files.size > 1) true else !file.selected
                                )
                            } else file
                        }

                        _state.update {
                            it.copy(
                                files = editedList,
                                selectedItemsCount = editedList.filter { file ->
                                    file.selected
                                }.size.let { selectedItems ->
                                    if (selectedItems == 0) return@let it.selectedItemsCount
                                    selectedItems
                                },
                                hasSelectedItems = editedList.any { file ->
                                    file.selected
                                }
                            )
                        }
                    }
                }

                is BrowseEvent.OnShowFilterBottomSheet -> {
                    _state.update {
                        it.copy(
                            bottomSheet = BrowseScreen.FILTER_BOTTOM_SHEET
                        )
                    }
                }

                is BrowseEvent.OnDismissBottomSheet -> {
                    _state.update {
                        it.copy(
                            bottomSheet = null
                        )
                    }
                }

                is BrowseEvent.OnShowAddDialog -> {
                    _state.update {
                        it.copy(
                            dialog = BrowseScreen.ADD_DIALOG,
                            selectedBooksAddDialog = emptyList()
                        )
                    }

                    getAddDialogBooksJob = viewModelScope.launch(Dispatchers.IO) {
                        _state.update {
                            it.copy(
                                loadingAddDialog = true
                            )
                        }

                        val books = _state.value.files.mapNotNull { file ->
                            ensureActive()
                            if (!file.selected) return@mapNotNull null

                            val nullableBook = getBookFromFileUseCase(
                                File(
                                    name = file.name,
                                    uri = file.uri.toString(),
                                    path = file.path,
                                    size = file.size,
                                    lastModified = file.lastModified,
                                    isDirectory = file.isDirectory
                                )
                            ).let {
                                if (it != null) {
                                    NullableBook.NotNull(it.first, it.second)
                                } else {
                                    NullableBook.Null(
                                        fileName = file.name,
                                        UIText.StringResource(resId = R.string.error_something_went_wrong)
                                    )
                                }
                            }

                            SelectableNullableBook(
                                data = nullableBook,
                                selected = true
                            )
                        }

                        if (books.isEmpty()) {
                            _state.update {
                                it.copy(
                                    loadingAddDialog = false,
                                    dialog = null
                                )
                            }
                            return@launch
                        }

                        _state.update {
                            it.copy(
                                selectedBooksAddDialog = books,
                                loadingAddDialog = false
                            )
                        }
                    }
                }

                is BrowseEvent.OnDismissAddDialog -> {
                    _state.update {
                        it.copy(
                            dialog = null
                        )
                    }
                    getAddDialogBooksJob?.cancel()
                }

                is BrowseEvent.OnActionAddDialog -> {
                    withContext(Dispatchers.Default) {
                        _state.value.selectedBooksAddDialog.mapNotNull {
                            if (it.data is NullableBook.NotNull && it.selected) return@mapNotNull it.data
                            return@mapNotNull null
                        }.ifEmpty { return@withContext }.forEach { nullableBook ->
                            addBookUseCase(
                                nullableBook.book,
                                nullableBook.coverImage
                            )
                        }

                        LibraryScreen.refreshListChannel.trySend(0)
                        LibraryScreen.scrollToPageCompositionChannel.trySend(0)

                        _effects.emit(BrowseEffect.OnNavigateToLibrary)
                        _effects.emit(BrowseEffect.OnBooksAdded)

                        _state.update {
                            it.copy(
                                dialog = null
                            )
                        }
                        onEvent(
                            BrowseEvent.OnRefreshList(
                                loading = false,
                                hideSearch = false
                            )
                        )
                        onEvent(BrowseEvent.OnClearSelectedFiles)
                    }
                }

                is BrowseEvent.OnSelectAddDialog -> {
                    withContext(Dispatchers.Default) {
                        val index = _state.value.selectedBooksAddDialog.indexOf(event.book)
                        if (index == -1) return@withContext

                        val editedList = _state.value.selectedBooksAddDialog.toMutableList()
                        editedList[index] = editedList[index].let {
                            it.copy(
                                selected = !it.selected
                            )
                        }

                        if (
                            !editedList
                                .filter { it.data is NullableBook.NotNull }
                                .any { it.selected }
                        ) {
                            return@withContext
                        }

                        _state.update {
                            it.copy(
                                selectedBooksAddDialog = editedList
                            )
                        }
                    }
                }

                is BrowseEvent.OnDismissDialog -> {
                    _state.update {
                        it.copy(
                            dialog = null
                        )
                    }
                }

                is BrowseEvent.OnUpdatePinnedPaths -> {
                    _effects.emit(BrowseEffect.OnUpdatePinnedPaths(event.path))
                }

                is BrowseEvent.OnNavigateToLibrary -> {
                    _effects.emit(BrowseEffect.OnNavigateToLibrary)
                }

                is BrowseEvent.OnNavigateToBrowseSettings -> {
                    _effects.emit(BrowseEffect.OnNavigateToBrowseSettings)
                }
            }
        }
    }

    private suspend inline fun <T> MutableStateFlow<T>.update(function: (T) -> T) {
        mutex.withLock {
            coroutineContext.ensureActive()
            this.value = function(this.value)
        }
    }
}
