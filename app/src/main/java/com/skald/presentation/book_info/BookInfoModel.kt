/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.book_info

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.skald.domain.use_case.book.CanResetCoverImageUseCase
import com.skald.domain.use_case.book.DeleteBookUseCase
import com.skald.domain.use_case.book.GetBookUseCase
import com.skald.domain.use_case.book.GetFileFromBookUseCase
import com.skald.domain.use_case.book.ResetCoverImageUseCase
import com.skald.domain.use_case.book.UpdateBookUseCase
import com.skald.domain.use_case.book.UpdateCoverImageUseCase
import com.skald.presentation.browse.BrowseScreen
import com.skald.presentation.history.HistoryScreen
import com.skald.presentation.library.LibraryScreen
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import kotlin.coroutines.coroutineContext

@HiltViewModel
class BookInfoModel @Inject constructor(
    private val updateCoverImageUseCase: UpdateCoverImageUseCase,
    private val updateBookUseCase: UpdateBookUseCase,
    private val getBookUseCase: GetBookUseCase,
    private val getFileFromBookUseCase: GetFileFromBookUseCase,
    private val deleteBookUseCase: DeleteBookUseCase,
    private val canResetCoverImageUseCase: CanResetCoverImageUseCase,
    private val resetCoverImageUseCase: ResetCoverImageUseCase,
    private val metadataSearch: com.skald.data.metadata.BookMetadataSearch
) : ViewModel() {

    private val mutex = Mutex()

    private val _state = MutableStateFlow(BookInfoState())
    val state = _state.asStateFlow()

    private val _effects = MutableSharedFlow<BookInfoEffect>()
    val effects = _effects.asSharedFlow()

    // Appended to on Main (onEvent) but iterated from Dispatchers.Default
    // (init/clear), so it must tolerate concurrent modification; a
    // copy-on-write list iterates over a snapshot. Finished jobs remove
    // themselves so it doesn't grow for the lifetime of the screen.
    private val eventStack = CopyOnWriteArrayList<Job>()

    fun onEvent(event: BookInfoEvent) {
        viewModelScope.launch {
            when (event) {
                is BookInfoEvent.OnShowDetailsBottomSheet -> {
                    _state.update {
                        it.copy(
                            bottomSheet = BookInfoScreen.DETAILS_BOTTOM_SHEET
                        )
                    }
                }

                is BookInfoEvent.OnShowChangeCoverBottomSheet -> {
                    _state.update {
                        it.copy(
                            bottomSheet = BookInfoScreen.CHANGE_COVER_BOTTOM_SHEET
                        )
                    }
                }

                is BookInfoEvent.OnSearchOnlineCovers -> {
                    _state.update {
                        it.copy(
                            bottomSheet = BookInfoScreen.ONLINE_COVER_BOTTOM_SHEET,
                            searchingCovers = true,
                            coverSearchFailed = false,
                            coverCandidates = emptyList()
                        )
                    }
                    withContext(Dispatchers.IO) {
                        val book = _state.value.book
                        val found = metadataSearch
                            .searchCovers(book.title, book.author.getAsString().orEmpty())
                            .getOrDefault(emptyList())
                        _state.update {
                            it.copy(
                                coverCandidates = found,
                                searchingCovers = false,
                                coverSearchFailed = found.isEmpty()
                            )
                        }
                    }
                }

                is BookInfoEvent.OnPickOnlineCover -> {
                    val url = event.candidate.coverUrl ?: return@launch
                    _state.update { it.copy(searchingCovers = true) }
                    withContext(Dispatchers.IO) {
                        metadataSearch.fetchCover(url)
                            .onSuccess { bitmap ->
                                updateCoverImageUseCase(_state.value.book.id, bitmap)
                                val updated = getBookUseCase(_state.value.book.id)?.coverImage
                                _state.update {
                                    it.copy(
                                        book = it.book.copy(coverImage = updated),
                                        bottomSheet = null,
                                        searchingCovers = false,
                                        canResetCover = canResetCoverImageUseCase(it.book.id)
                                    )
                                }
                            }
                            .onFailure {
                                _state.update { state ->
                                    state.copy(searchingCovers = false, coverSearchFailed = true)
                                }
                            }
                    }
                }

                is BookInfoEvent.OnChangeCover -> {
                    withContext(Dispatchers.Default) {
                        updateCoverImageUseCase(_state.value.book.id, event.image)
                        val updatedCoverImage = getBookUseCase(_state.value.book.id)?.coverImage
                            ?: return@withContext

                        _state.update {
                            it.copy(
                                book = it.book.copy(
                                    coverImage = updatedCoverImage
                                ),
                                bottomSheet = null,
                                canResetCover = canResetCoverImageUseCase(it.book.id)
                            )
                        }

                        LibraryScreen.refreshListChannel.trySend(0)
                        HistoryScreen.refreshListChannel.trySend(0)

                        _effects.emit(BookInfoEffect.OnChangedCover)
                    }
                }

                is BookInfoEvent.OnResetCover -> {
                    withContext(Dispatchers.Default) {
                        val result = resetCoverImageUseCase(_state.value.book.id)
                        if (!result) {
                            _effects.emit(BookInfoEffect.OnErrorResetCover)
                            return@withContext
                        }

                        val book = getBookUseCase(_state.value.book.id)
                        if (book == null) {
                            _effects.emit(BookInfoEffect.OnErrorResetCover)
                            return@withContext
                        }

                        _state.update {
                            it.copy(
                                book = book,
                                bottomSheet = null,
                                canResetCover = false
                            )
                        }

                        LibraryScreen.refreshListChannel.trySend(0)
                        HistoryScreen.refreshListChannel.trySend(0)

                        _effects.emit(BookInfoEffect.OnResetCover)
                    }
                }

                is BookInfoEvent.OnDeleteCover -> {
                    withContext(Dispatchers.Default) {
                        updateCoverImageUseCase(_state.value.book.id, null)
                        _state.update {
                            it.copy(
                                book = it.book.copy(
                                    coverImage = null
                                ),
                                bottomSheet = null,
                                canResetCover = canResetCoverImageUseCase(it.book.id)
                            )
                        }

                        LibraryScreen.refreshListChannel.trySend(0)
                        HistoryScreen.refreshListChannel.trySend(0)

                        _effects.emit(BookInfoEffect.OnDeletedCover)
                    }
                }

                is BookInfoEvent.OnCheckCoverReset -> {
                    withContext(Dispatchers.Default) {
                        if (_state.value.book.id == -1) return@withContext
                        val canResetCover = canResetCoverImageUseCase(_state.value.book.id)
                        _state.update {
                            it.copy(
                                canResetCover = canResetCover
                            )
                        }
                    }
                }

                is BookInfoEvent.OnDismissBottomSheet -> {
                    _state.update {
                        it.copy(
                            bottomSheet = null
                        )
                    }
                }

                // Book metadata search (manual, on-demand)
                is BookInfoEvent.OnShowMetadataSearchBottomSheet -> {
                    _state.update {
                        it.copy(
                            bottomSheet = BookInfoScreen.METADATA_SEARCH_BOTTOM_SHEET,
                            metadataSearchQueryTitle = _state.value.book.title,
                            metadataSearchQueryAuthor = _state.value.book.author.getAsString().orEmpty(),
                            metadataCandidates = emptyList(),
                            searchingMetadata = false,
                            metadataSearchFailed = false
                        )
                    }
                }

                is BookInfoEvent.OnSearchMetadata -> {
                    _state.update {
                        it.copy(
                            searchingMetadata = true,
                            metadataSearchFailed = false,
                            metadataCandidates = emptyList()
                        )
                    }
                    withContext(Dispatchers.IO) {
                        val found = metadataSearch
                            .searchCovers(event.title, event.author)
                            .getOrDefault(emptyList())
                        _state.update {
                            it.copy(
                                metadataCandidates = found,
                                searchingMetadata = false,
                                metadataSearchFailed = found.isEmpty()
                            )
                        }
                    }
                }

                is BookInfoEvent.OnApplyMetadataCandidate -> {
                    val candidate = event.candidate
                    _state.update { it.copy(searchingMetadata = true) }
                    withContext(Dispatchers.IO) {
                        // Fetch description if available from a source that provides one
                        val description = when (candidate.source) {
                            com.skald.data.metadata.MetadataSource.OPEN_LIBRARY ->
                                metadataSearch.description(candidate.sourceId).getOrNull()
                            com.skald.data.metadata.MetadataSource.RANOBEDB ->
                                metadataSearch.ranobeDescription(candidate.sourceId).getOrNull()
                            com.skald.data.metadata.MetadataSource.WEBNOVELDB ->
                                metadataSearch.webNovelDBDescription(candidate.sourceId).getOrNull()
                            else -> null
                        }

                        // Metadata first, cover second. The cover is saved by
                        // reading the book fresh from the database, so it must be
                        // the *last* write — updating the stale copy afterwards
                        // would revert coverImage to the old value and the cover
                        // would never appear, even after a refresh.
                        val updatedBook = _state.value.book.copy(
                            title = candidate.title,
                            author = com.skald.core.ui.UIText.StringValue(candidate.author),
                            description = description ?: _state.value.book.description
                        )
                        updateBookUseCase(updatedBook)

                        // Fetch and apply cover (async, saves URI to DB)
                        if (candidate.coverUrl != null) {
                            metadataSearch.fetchCover(candidate.coverUrl!!)
                                .onSuccess { bitmap ->
                                    updateCoverImageUseCase(_state.value.book.id, bitmap)
                                }
                                .onFailure { }
                        }

                        // Re-read the book to get the cover URI that updateCoverImageUseCase saved
                        val refreshed = getBookUseCase(_state.value.book.id)

                        _state.update { state ->
                            state.copy(
                                book = refreshed ?: updatedBook,
                                bottomSheet = null,
                                searchingMetadata = false,
                                metadataSearchFailed = false,
                                metadataCandidates = emptyList(),
                                canResetCover = canResetCoverImageUseCase(state.book.id)
                            )
                        }

                        LibraryScreen.refreshListChannel.trySend(0)
                        HistoryScreen.refreshListChannel.trySend(0)

                        _effects.emit(BookInfoEffect.OnTitleChanged)
                        _effects.emit(BookInfoEffect.OnAuthorChanged)
                        _effects.emit(BookInfoEffect.OnDescriptionChanged)
                        if (candidate.coverUrl != null) {
                            _effects.emit(BookInfoEffect.OnChangedCover)
                        }
                    }
                }

                is BookInfoEvent.OnDismissMetadataSearchBottomSheet -> {
                    _state.update {
                        it.copy(
                            bottomSheet = null,
                            metadataSearchQueryTitle = "",
                            metadataSearchQueryAuthor = "",
                            metadataCandidates = emptyList(),
                            searchingMetadata = false,
                            metadataSearchFailed = false
                        )
                    }
                }

                is BookInfoEvent.OnShowTitleDialog -> {
                    _state.update {
                        it.copy(
                            dialog = BookInfoScreen.TITLE_DIALOG
                        )
                    }
                }

                is BookInfoEvent.OnActionTitleDialog -> {
                    withContext(Dispatchers.Default) {
                        _state.update {
                            it.copy(
                                book = it.book.copy(
                                    title = event.title
                                )
                            )
                        }
                        updateBookUseCase(_state.value.book)

                        LibraryScreen.refreshListChannel.trySend(0)
                        HistoryScreen.refreshListChannel.trySend(0)

                        _effects.emit(BookInfoEffect.OnTitleChanged)
                    }
                }

                is BookInfoEvent.OnShowAuthorDialog -> {
                    _state.update {
                        it.copy(
                            dialog = BookInfoScreen.AUTHOR_DIALOG
                        )
                    }
                }

                is BookInfoEvent.OnActionAuthorDialog -> {
                    withContext(Dispatchers.Default) {
                        _state.update {
                            it.copy(
                                book = it.book.copy(
                                    author = event.author
                                )
                            )
                        }
                        updateBookUseCase(_state.value.book)

                        LibraryScreen.refreshListChannel.trySend(0)
                        HistoryScreen.refreshListChannel.trySend(0)

                        _effects.emit(BookInfoEffect.OnAuthorChanged)
                    }
                }

                is BookInfoEvent.OnShowDescriptionDialog -> {
                    _state.update {
                        it.copy(
                            dialog = BookInfoScreen.DESCRIPTION_DIALOG
                        )
                    }
                }

                is BookInfoEvent.OnActionDescriptionDialog -> {
                    withContext(Dispatchers.Default) {
                        _state.update {
                            it.copy(
                                book = it.book.copy(
                                    description = event.description
                                )
                            )
                        }
                        updateBookUseCase(_state.value.book)

                        LibraryScreen.refreshListChannel.trySend(0)
                        HistoryScreen.refreshListChannel.trySend(0)

                        _effects.emit(BookInfoEffect.OnDescriptionChanged)
                    }
                }

                is BookInfoEvent.OnShowPathDialog -> {
                    _state.update {
                        it.copy(
                            dialog = BookInfoScreen.PATH_DIALOG
                        )
                    }
                }

                is BookInfoEvent.OnActionPathDialog -> {
                    withContext(Dispatchers.Default) {
                        _state.update {
                            it.copy(
                                book = it.book.copy(
                                    filePath = event.path
                                ),
                                loadingFile = true
                            )
                        }
                        updateBookUseCase(_state.value.book)

                        LibraryScreen.refreshListChannel.trySend(0)
                        HistoryScreen.refreshListChannel.trySend(0)

                        _effects.emit(BookInfoEffect.OnPathChanged)

                        val file = getFileFromBookUseCase(_state.value.book.id)
                        _state.update {
                            it.copy(
                                file = file,
                                loadingFile = false
                            )
                        }
                    }
                }

                is BookInfoEvent.OnShowDeleteDialog -> {
                    _state.update {
                        it.copy(
                            dialog = BookInfoScreen.DELETE_DIALOG
                        )
                    }
                }

                is BookInfoEvent.OnActionDeleteDialog -> {
                    withContext(Dispatchers.Default) {
                        _state.update {
                            it.copy(
                                dialog = null,
                                bottomSheet = null
                            )
                        }
                        deleteBookUseCase(_state.value.book)

                        LibraryScreen.refreshListChannel.trySend(0)
                        HistoryScreen.refreshListChannel.trySend(0)
                        BrowseScreen.refreshListChannel.trySend(Unit)

                        _effects.emit(BookInfoEffect.OnBookDeleted)
                        _effects.emit(BookInfoEffect.OnNavigateBack)
                    }
                }

                is BookInfoEvent.OnShowMoveDialog -> {
                    _state.update {
                        it.copy(
                            dialog = BookInfoScreen.MOVE_DIALOG
                        )
                    }
                }

                is BookInfoEvent.OnActionMoveDialog -> {
                    withContext(Dispatchers.Default) {
                        _state.update {
                            it.copy(
                                book = it.book.copy(
                                    categories = event.selectedCategories.map { it.id }
                                ),
                                dialog = null,
                                bottomSheet = null
                            )
                        }
                        updateBookUseCase(_state.value.book)

                        LibraryScreen.refreshListChannel.trySend(0)
                        HistoryScreen.refreshListChannel.trySend(0)

                        _effects.emit(BookInfoEffect.OnBookMoved)
                    }
                }

                is BookInfoEvent.OnDismissDialog -> {
                    _state.update {
                        it.copy(
                            dialog = null
                        )
                    }
                }

                is BookInfoEvent.OnNavigateBack -> {
                    _effects.emit(BookInfoEffect.OnNavigateBack)
                }

                is BookInfoEvent.OnNavigateToLibrarySettings -> {
                    _effects.emit(BookInfoEffect.OnNavigateToLibrarySettings)
                }

                is BookInfoEvent.OnNavigateToReader -> {
                    _effects.emit(BookInfoEffect.OnNavigateToReader)
                }
            }
        }.also { job ->
            eventStack.add(job)
            job.invokeOnCompletion { eventStack.remove(job) }
        }
    }

    fun init(
        bookId: Int,
        changePath: Boolean
    ) {
        viewModelScope.launch(Dispatchers.Default) {
            val book = getBookUseCase(bookId)

            if (book == null) {
                _effects.emit(BookInfoEffect.OnNavigateBack)
                return@launch
            }

            clear()

            _state.update {
                BookInfoState(
                    book = book
                )
            }

            if (changePath) onEvent(BookInfoEvent.OnShowPathDialog)
            onEvent(BookInfoEvent.OnCheckCoverReset)

            val file = getFileFromBookUseCase(bookId)
            _state.update {
                it.copy(
                    file = file,
                    loadingFile = false
                )
            }
        }
    }

    fun clearAsync() {
        viewModelScope.launch {
            eventStack.forEach { job ->
                job.cancel()
            }
            _state.update { BookInfoState() }
        }
    }

    suspend fun clear() {
        // Snapshot: new events may be appended while we wait on the joins.
        eventStack.toList().forEach { job ->
            job.cancel()
            job.join()
        }
        _state.update { BookInfoState() }
    }

    private suspend inline fun <T> MutableStateFlow<T>.update(function: (T) -> T) {
        mutex.withLock {
            coroutineContext.ensureActive()
            this.value = function(this.value)
        }
    }
}