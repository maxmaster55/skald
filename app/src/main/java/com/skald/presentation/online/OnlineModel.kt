/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.online

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.skald.domain.model.source.OnlineBook
import com.skald.domain.repository.OnlineSourceRepository
import com.skald.domain.use_case.book.SearchBooksUseCase
import com.skald.presentation.library.LibraryScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.skald.data.source.PinnedSources

/** One row of the online catalog list: the remote book plus its local state. */
data class OnlineBookUi(
    val book: OnlineBook,
    /** Stable across sources: what download and import tracking key off. */
    val key: String = "${book.sourceId}:${book.remoteId}"
)

data class OnlineState(
    val sources: List<String> = emptyList(),
    val source: String = "",
    /** Catalogs searched together. Empty means just [source]. */
    val pinned: Set<String> = emptySet(),
    val query: String = "",
    val books: List<OnlineBookUi> = emptyList(),
    val loading: Boolean = false,
    /** The last fetch failed; distinct from a successful fetch that found nothing. */
    val error: Boolean = false,
    /** remoteId+source of the book currently downloading, if any. */
    val downloadingKey: String? = null,
    val downloadProgress: Float = 0f,
    /** Keys imported this session — rows show "in library" instead of Download. */
    val importedKeys: Set<String> = emptySet(),
    /** Chapter list of the open detail sheet, paged [OnlineModel.CHAPTERS_PAGE] at a time. */
    val detailChapters: List<com.skald.domain.model.source.OnlineChapter> = emptyList(),
    val chaptersLoading: Boolean = false,
    /** The chapter list has no more pages. */
    val chaptersExhausted: Boolean = false,
    /** Chapter currently being fetched for reading, if any. */
    val chapterBusyIndex: Int? = null,
    /** Chapters already present in the file for the open book. */
    val downloadedChapters: Int = 0,
    /** Library id of the open book's incremental import, when known. */
    val importedBookId: Int? = null,
    /** Genre-driven suggestions shown above the catalog rows. */
    val recommended: List<OnlineBookUi> = emptyList(),
    /** The top local genre the current recommendations were built from. */
    val recommendedGenre: String? = null,
    /** Genres harvested from the local shelf, most-read first. */
    val localGenres: List<String> = emptyList(),
    /** Active topic feed (genre chip); null means plain popular/search. */
    val selectedTopic: String? = null,
    /** Key of the book whose detail sheet is open, if any. */
    val openDetailKey: String? = null
) {
    val showPopularHeader: Boolean
        get() = query.isBlank() && books.isNotEmpty()

    fun findOpenBook(): OnlineBookUi? =
        openDetailKey?.let { key -> (books + recommended).firstOrNull { it.key == key } }
}

sealed interface OnlineEffect {
    data object AddedToLibrary : OnlineEffect

    data object DownloadFailed : OnlineEffect

    data object ChapterFailed : OnlineEffect

    /** Chapter(s) ready: jump into the reader at [readerIndex]. */
    data class OpenBook(val bookId: Int, val readerIndex: Int) : OnlineEffect
}

/**
 * Drives the online catalogs screen: popular books when no query is set,
 * live search otherwise, and downloads that land in the library like any
 * imported file.
 *
 * One catalog request runs at a time ([catalogJob]); a newer keystroke or
 * source switch cancels the older one, and stale answers are dropped on
 * arrival, so a slow response can never overwrite fresher results.
 * Downloads are deliberately serialized: one progress bar at a time keeps
 * the UI honest about what is actually happening.
 */
/** Chapters fetched per page in the detail sheet. */
const val CHAPTERS_PAGE = 20

/** Hard ceiling for one chapter fetch; a stuck source must never spin forever. */
/**
 * One chapter page is a single HTTP fetch; a site that cannot answer in this
 * long is down, not slow. The old 90s meant a dead source held the chapter
 * list unresponsive -- every other tap is ignored while one is in flight --
 * for a minute and a half before admitting failure.
 */
const val CHAPTER_FETCH_TIMEOUT_MS = 30_000L

@HiltViewModel
class OnlineModel @Inject constructor(
    private val repository: OnlineSourceRepository,
    private val searchBooksUseCase: SearchBooksUseCase,
    private val settingsManager: com.skald.data.settings.SettingsManager,
    private val importer: com.skald.data.download.OnlineBookImporter
) : ViewModel() {

    private val _state = MutableStateFlow(OnlineState())
    val state = _state.asStateFlow()

    private val _effects = MutableSharedFlow<OnlineEffect>()
    val effects: SharedFlow<OnlineEffect> = _effects.asSharedFlow()

    private var catalogJob: Job? = null
    private var downloadJob: Job? = null
    private var chapterJob: Job? = null

    init {
        // Cheap map lookup, no IO: the repository resolves its source set
        // synchronously from DI multibindings.
        val sources = repository.sources
        // The user's persisted pick wins when it still exists; otherwise the
        // first registered source. The welcome-screen selector writes the
        // same preference, so both entry points stay in agreement.
        val persisted = settingsManager.onlineSource.lastValue
            .takeIf { it in sources }
        val pinned = PinnedSources.decode(settingsManager.pinnedSources.lastValue)
        _state.update {
            it.copy(
                sources = sources,
                source = persisted ?: sources.firstOrNull() ?: "",
                pinned = pinned
            )
        }
        viewModelScope.launch {
            fetchPopular()
            // Local genres feed both the chip row and the rail; computed once
            // here and refreshed whenever recommendations re-fetch.
            refreshLocalGenres()
            fetchRecommendations()
        }
        // Deep-link from the library's "search online" suggestion.
        OnlineSearchBus.consumePendingQuery()?.let { onQueryChange(it) }
    }

    /**
     * Harvests genres from the local shelf, most-read first. Drives the
     * "Browse by genre" chips and the recommendation rail's topics.
     */
    private suspend fun refreshLocalGenres(): List<String> {
        val shelf = runCatching { searchBooksUseCase("") }.getOrDefault(emptyList())
        val genres = shelf
            .flatMap { it.genres }
            .filter { it.isNotBlank() }
            .distinct()
        _state.update { it.copy(localGenres = genres) }
        return genres
    }

    /** Switches the catalog to a genre topic feed (or back to popular). */
    fun onTopicChange(topic: String?) {
        catalogJob?.cancel()
        _state.update { it.copy(selectedTopic = topic, query = "") }
        retry()
    }

    /** Opens/closes the detail sheet for a catalog entry. */
    fun onDetailChange(key: String?) {
        // Everything below is per-book, and fetchChapters() APPENDS because it
        // pages one book's chapter list. Without this reset, opening a second
        // book kept the first book's chapters and paged the new one in after
        // them -- so "chapter 1" fetched the previous book's URL, which stalls
        // until the 90s timeout and reads as loading forever.
        if (key != _state.value.openDetailKey) {
            chapterJob?.cancel()
            _state.update {
                it.copy(
                    openDetailKey = key,
                    detailChapters = emptyList(),
                    chaptersExhausted = false,
                    chaptersLoading = false,
                    chapterBusyIndex = null,
                    downloadedChapters = 0,
                    importedBookId = null
                )
            }
        } else {
            _state.update { it.copy(openDetailKey = key) }
        }
        if (key != null) {
            fetchChapters()
        }
    }

    fun loadMoreChapters() {
        if (!_state.value.chaptersExhausted) fetchChapters()
    }

    /** Pages the chapter list of the open detail book, [CHAPTERS_PAGE] at a time. */
    private fun fetchChapters() {
        val entry = _state.value.findOpenBook() ?: return
        val forKey = entry.key
        viewModelScope.launch {
            val remoteId = entry.book.remoteId
            _state.update {
                it.copy(
                    chaptersLoading = true,
                    importedBookId = importer.importedBookIdFor(remoteId),
                    downloadedChapters = (importer.readMeta(remoteId)?.downloaded ?: -1) + 1
                )
            }
            val all = repository.chapters(entry.book).getOrElse {
                _state.update { it.copy(chaptersLoading = false) }
                return@launch
            }
            // The user can open another book while this page is in flight;
            // appending it then would corrupt the new book's list the same way.
            if (_state.value.openDetailKey != forKey) return@launch
            val from = _state.value.detailChapters.size
            val page = all.drop(from).take(CHAPTERS_PAGE)
            _state.update {
                it.copy(
                    detailChapters = it.detailChapters + page,
                    chaptersLoading = false,
                    chaptersExhausted = from + page.size >= all.size
                )
            }
        }
    }

    /**
     * Metadata-only import: the book lands on the shelf with chapter 1
     * included — a header-only file would sit there unreadable — while the
     * rest streams in chapter by chapter as the user reads.
     */
    fun importMetadataOnly() {
        val entry = _state.value.findOpenBook() ?: return
        if (_state.value.chapterBusyIndex != null) return
        chapterJob?.cancel()
        chapterJob = viewModelScope.launch {
            // Fast path first: the book lands on the shelf and the UI says so
            // immediately — chapter content streams in afterwards, in the
            // background, so a slow source never looks like a hang.
            val bookId = importer.importMetadataOnly(entry.book, entry.book.coverUrl).getOrNull()
            if (bookId == null) {
                _effects.emit(OnlineEffect.ChapterFailed)
                return@launch
            }
            _state.update {
                it.copy(importedKeys = it.importedKeys + entry.key, importedBookId = bookId)
            }
            LibraryScreen.refreshListChannel.trySend(0)
            _effects.emit(OnlineEffect.AddedToLibrary)

            val chapters = _state.value.detailChapters.ifEmpty {
                repository.chapters(entry.book).getOrDefault(emptyList()).take(1)
            }
            val first = chapters.firstOrNull() ?: return@launch
            _state.update { it.copy(chapterBusyIndex = 0) }
            try {
                val text = withTimeout(CHAPTER_FETCH_TIMEOUT_MS) {
                    repository.chapterContent(entry.book, first)
                }.getOrElse {
                    _effects.emit(OnlineEffect.ChapterFailed)
                    return@launch
                }
                importer.appendChapter(entry.book, first.title, text)
                    .onSuccess {
                        _state.update { it.copy(downloadedChapters = 1) }
                        // Re-shelf refresh so the book opens readable now.
                        LibraryScreen.refreshListChannel.trySend(0)
                    }
                    .onFailure { _effects.emit(OnlineEffect.ChapterFailed) }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                _effects.emit(OnlineEffect.ChapterFailed)
            } finally {
                _state.update { it.copy(chapterBusyIndex = null) }
            }
        }
    }

    /**
     * LNReader-style reading: make sure the book is imported, then fetch and
     * append every chapter up to [index] sequentially, and open the reader
     * right at it.
     */
    fun readChapter(index: Int) {
        val entry = _state.value.findOpenBook() ?: return
        if (_state.value.chapterBusyIndex != null) return

        chapterJob?.cancel()
        chapterJob = viewModelScope.launch {
            try {
                var bookId = _state.value.importedBookId
                if (bookId == null) {
                    bookId = importer.importMetadataOnly(entry.book, entry.book.coverUrl).getOrNull()
                    if (bookId == null) {
                        _effects.emit(OnlineEffect.ChapterFailed)
                        return@launch
                    }
                    _state.update {
                        it.copy(importedKeys = it.importedKeys + entry.key, importedBookId = bookId)
                    }
                }

                val meta = importer.readMeta(entry.book.remoteId)
                for (i in (meta?.downloaded ?: -1) + 1..index) {
                    val chapter = _state.value.detailChapters.getOrNull(i) ?: break
                    _state.update { it.copy(chapterBusyIndex = i) }
                    val content = try {
                        withTimeout(CHAPTER_FETCH_TIMEOUT_MS) {
                            repository.chapterContent(entry.book, chapter)
                        }.getOrElse {
                            _effects.emit(OnlineEffect.ChapterFailed)
                            return@launch
                        }
                    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                        _effects.emit(OnlineEffect.ChapterFailed)
                        return@launch
                    }
                    importer.appendChapter(entry.book, chapter.title, content).getOrElse {
                        _effects.emit(OnlineEffect.ChapterFailed)
                        return@launch
                    }
                    _state.update { it.copy(downloadedChapters = i + 1) }
                }

                LibraryScreen.refreshListChannel.trySend(0)
                _effects.emit(OnlineEffect.OpenBook(bookId = bookId, readerIndex = index))
            } finally {
                _state.update { it.copy(chapterBusyIndex = null) }
            }
        }
    }

    fun onQueryChange(raw: String) {
        // Typing takes over the feed from any genre chip; clearing the field
        // hands the viewport back to whatever chip was selected.
        _state.update {
            it.copy(
                query = raw,
                selectedTopic = if (raw.isNotBlank()) null else it.selectedTopic
            )
        }
        catalogJob?.cancel()

        val query = raw.trim()
        if (query.isEmpty()) {
            viewModelScope.launch {
                val topic = _state.value.selectedTopic
                when {
                    topic != null -> fetchTopic(topic)
                    else -> fetchPopular()
                }
            }
            return
        }
        catalogJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, books = emptyList(), error = false) }
            delay(SEARCH_DEBOUNCE_MS)
            fetchSearch(query)
        }
    }

    fun onSourceChange(sourceId: String) {
        if (_state.value.source == sourceId) return
        _state.update { it.copy(source = sourceId) }
        // Persist so the welcome-screen selector and the next launch agree.
        settingsManager.onlineSource.update(sourceId)
        retry()
    }

    fun retry() {
        catalogJob?.cancel()
        viewModelScope.launch {
            val query = _state.value.query.trim()
            when {
                query.isNotEmpty() -> fetchSearch(query)
                _state.value.selectedTopic != null ->
                    fetchTopic(_state.value.selectedTopic.orEmpty())
                else -> fetchPopular()
            }
        }
    }

    fun download(book: OnlineBook) {
        if (_state.value.downloadingKey != null) return
        val key = "${book.sourceId}:${book.remoteId}"

        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            _state.update { it.copy(downloadingKey = key, downloadProgress = 0f) }
            repository.downloadToLibrary(
                book = book,
                onProgress = { fraction ->
                    // Called on the importer's IO thread; StateFlow is safe to
                    // update from there.
                    _state.update { it.copy(downloadProgress = fraction) }
                }
            ).collect { result ->
                result.fold(
                    onSuccess = {
                        _state.update {
                            it.copy(
                                downloadingKey = null,
                                importedKeys = it.importedKeys + key
                            )
                        }
                        // The new book must be on the shelf when the user gets
                        // back: same channel every other import path uses.
                        LibraryScreen.refreshListChannel.trySend(0)
                        _effects.emit(OnlineEffect.AddedToLibrary)
                    },
                    onFailure = {
                        _state.update { it.copy(downloadingKey = null) }
                        _effects.emit(OnlineEffect.DownloadFailed)
                    }
                )
            }
        }
    }

    private suspend fun fetchPopular() {
        val source = _state.value.source
        if (source.isEmpty()) return
        _state.update { it.copy(loading = true, error = false) }
        applyResults(scopeKey = listOf(source).scopeKey(), query = "", result = repository.popular(source).first())
    }

    /**
     * Builds the "Because you read …" rail from the local shelf: distinct
     * genres sorted by frequency, then one catalog query for them. An empty
     * library or an empty answer simply means no rail — never an error.
     */
    private suspend fun fetchRecommendations() {
        val topics = refreshLocalGenres()
            .groupBy { it }
            .keys
            .take(MAX_RECOMMENDED_GENRES)
        if (topics.isEmpty()) return

        val source = _state.value.source
        if (source.isEmpty()) return
        val recommended = repository.recommended(source, topics).first().getOrNull().orEmpty()
        if (recommended.isEmpty()) return
        _state.update {
            it.copy(
                recommended = recommended.map(::OnlineBookUi),
                recommendedGenre = topics.first()
            )
        }
    }

    /** One genre chip's feed: the same topic query recommendations use. */
    private suspend fun fetchTopic(topic: String) {
        val source = _state.value.source
        if (source.isEmpty()) return
        _state.update { it.copy(loading = true, error = false) }
        applyResults(
            scopeKey = listOf(source).scopeKey(),
            query = "",
            result = repository.recommended(source, listOf(topic)).first()
        )
    }

    private suspend fun fetchSearch(query: String) {
        val scope = _state.value.searchScope()
        if (scope.isEmpty()) return
        // Pinning is a search-only notion: the popular and genre feeds stay on
        // the one selected catalog, because "popular across 170 sites" is not
        // a feed anybody asked for.
        val result = if (scope.size == 1) {
            repository.search(scope.single(), query).first()
        } else {
            repository.searchAcross(scope, query).first()
        }
        applyResults(scopeKey = scope.scopeKey(), query = query, result = result)
    }

    /** Catalogs a search covers: the pinned set, or just the selected one. */
    private fun OnlineState.searchScope(): List<String> =
        pinned.takeIf { it.isNotEmpty() }?.toList() ?: listOfNotNull(source.takeIf { it.isNotEmpty() })

    /** Order-independent identity of a search scope, for staleness checks. */
    private fun List<String>.scopeKey(): String = sorted().joinToString(",")

    /** Toggles whether [sourceId] takes part in multi-catalog search. */
    fun onPinToggle(sourceId: String) {
        val pinned = PinnedSources.toggle(_state.value.pinned, sourceId)
        _state.update { it.copy(pinned = pinned) }
        settingsManager.pinnedSources.update(PinnedSources.encode(pinned))
        if (_state.value.query.isNotBlank()) retry()
    }

    private fun applyResults(scopeKey: String, query: String, result: Result<List<OnlineBook>>) {
        _state.update { current ->
            // A late answer to a question the screen is no longer asking (the
            // user kept typing, switched source, or changed the pins) is
            // discarded, not shown.
            // Popular and genre feeds are always single-source; only a search
            // can span the pinned set, so the two are compared differently.
            val expected = if (query.isEmpty()) {
                listOf(current.source).scopeKey()
            } else {
                current.searchScope().scopeKey()
            }
            if (expected != scopeKey || current.query.trim() != query) return@update current
            result.fold(
                onSuccess = { books ->
                    current.copy(
                        books = books.map(::OnlineBookUi),
                        loading = false,
                        error = false
                    )
                },
                onFailure = {
                    current.copy(books = emptyList(), loading = false, error = true)
                }
            )
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
        const val MAX_RECOMMENDED_GENRES = 3
    }
}
