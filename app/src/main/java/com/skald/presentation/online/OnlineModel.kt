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
    /**
     * The failed attempt was a sweep across several pinned catalogs. The
     * failure card reads differently then — "retry the search" instead of
     * "switch source" — because the advice that unblocks the user differs.
     */
    val errorFromPinnedSearch: Boolean = false,
    /** remoteId+source of the book currently downloading, if any. */
    val downloadingKey: String? = null,
    val downloadProgress: Float = 0f,
    /** Keys imported this session — rows show "in library" instead of Download. */
    val importedKeys: Set<String> = emptySet(),
    /** Chapter list of the open detail sheet, paged [OnlineModel.CHAPTERS_PAGE] at a time. */
    val detailChapters: List<com.skald.domain.model.source.OnlineChapter> = emptyList(),
    val chaptersLoading: Boolean = false,
    /** The last chapter-list fetch failed AND nothing was stored for this book. */
    val chaptersError: Boolean = false,
    /** The chapter list has no more pages. */
    val chaptersExhausted: Boolean = false,
    /** Chapter currently being fetched, if any. */
    val chapterBusyIndex: Int? = null,
    /**
     * Positions whose text is on disk. A set, not a count: chapters download in
     * whatever order they are tapped, so "everything below N" cannot describe
     * what the user has.
     */
    val downloadedPositions: Set<Int> = emptySet(),
    /** Chapters queued or downloading in the current batch, by position. */
    val downloadingPositions: Set<Int> = emptySet(),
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

    /** How many of the listed chapters are downloaded. */
    val downloadedCount: Int get() = detailChapters.count { it.index in downloadedPositions }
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
    private val importer: com.skald.data.download.OnlineBookImporter,
    private val database: com.skald.data.local.room.BookDatabase
) : ViewModel() {

    private val chapterDao get() = database.onlineChapterDao

    private val _state = MutableStateFlow(OnlineState())
    val state = _state.asStateFlow()

    // Buffered and dropping: a UI effect (a snackbar) must never be able to
    // stall its producer. The default zero-capacity flow suspends emit() until
    // the collector frees a slot, so one slow snackbar left the chapter row
    // spinning forever with the fetch long finished.
    private val _effects = MutableSharedFlow<OnlineEffect>(
        extraBufferCapacity = 16,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )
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
                    downloadedPositions = emptySet(),
                    downloadingPositions = emptySet(),
                    chaptersError = false,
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
        if (!_state.value.chaptersExhausted) fetchChapters(more = true)
    }

    /**
     * Pages the chapter list of the open detail book.
     *
     * The stored list is shown FIRST and the network only ever adds to it. The
     * old flow went straight to the source and kept nothing, so a catalog that
     * timed out left the sheet with no chapters at all — the screen the user
     * described as showing "nothing": not the downloaded ones, not the online
     * ones. Chapters now outlive the request that fetched them.
     */
    private fun fetchChapters(more: Boolean = false) {
        val entry = _state.value.findOpenBook() ?: return
        val forKey = entry.key
        viewModelScope.launch {
            val remoteId = entry.book.remoteId
            _state.update {
                it.copy(chaptersLoading = true, importedBookId = importer.importedBookIdFor(remoteId))
            }

            // Anything already known, on screen immediately — network or not.
            val want = wantedRows(more)
            val stored = chapterDao.forBook(forKey)
            if (stored.isNotEmpty() && _state.value.openDetailKey == forKey) {
                showStored(forKey, stored, want)
            }

            val remote = repository.chapters(entry.book).getOrElse {
                // A failure is only an error when it leaves the user with
                // nothing; with a stored list this is just a stale refresh.
                _state.update { st ->
                    st.copy(chaptersLoading = false, chaptersError = st.detailChapters.isEmpty())
                }
                return@launch
            }
            if (_state.value.openDetailKey != forKey) return@launch

            chapterDao.upsertKeepingDownloads(
                remote.mapIndexedNotNull { position, chapter ->
                    val url = chapter.url ?: return@mapIndexedNotNull null
                    com.skald.data.local.dto.OnlineChapterEntity(
                        bookKey = forKey,
                        position = position,
                        title = chapter.title,
                        url = url
                    )
                }
            )
            adoptLegacyProgress(forKey, remoteId)
            if (_state.value.openDetailKey != forKey) return@launch
            showStored(forKey, chapterDao.forBook(forKey), want)
        }
    }

    /** How many rows the list should show after this fetch. */
    private fun wantedRows(more: Boolean): Int {
        val shown = _state.value.detailChapters.size
        return if (more) shown + CHAPTERS_PAGE else maxOf(shown, CHAPTERS_PAGE)
    }

    /** Publishes the stored list up to [want] rows, plus its downloaded state. */
    private suspend fun showStored(
        key: String,
        stored: List<com.skald.data.local.dto.OnlineChapterEntity>,
        want: Int
    ) {
        if (stored.isEmpty()) {
            _state.update { it.copy(chaptersLoading = false) }
            return
        }
        val shown = want.coerceAtLeast(CHAPTERS_PAGE).coerceAtMost(stored.size)
        _state.update { st ->
            if (st.openDetailKey != key) return@update st
            st.copy(
                detailChapters = stored.take(shown).map { row ->
                    com.skald.domain.model.source.OnlineChapter(
                        index = row.position,
                        title = row.title,
                        url = row.url
                    )
                },
                downloadedPositions = stored.filter { it.downloaded }.map { it.position }.toSet(),
                chaptersLoading = false,
                chaptersError = false,
                chaptersExhausted = shown >= stored.size
            )
        }
    }

    /**
     * Carries a pre-table install's progress into the table: books downloaded
     * before chapters were tracked keep showing as downloaded instead of
     * silently reverting to "not downloaded" on upgrade.
     */
    private suspend fun adoptLegacyProgress(key: String, remoteId: String) {
        val stored = chapterDao.forBook(key)
        if (stored.isEmpty() || stored.any { it.downloaded }) return
        val recovered = importer.adoptLegacyDownload(remoteId).ifEmpty {
            // No old file to split: an install that used the incremental path
            // still has its high-water mark, and those chapters are on disk.
            val legacy = importer.readMeta(remoteId)?.downloaded ?: -1
            if (legacy < 0) return
            (0..legacy).associateWith { 0 }
        }
        stored.filter { it.position in recovered.keys }.forEach { row ->
            chapterDao.markDownloaded(key, row.url, recovered[row.position] ?: 0)
        }
    }

    /**
     * Metadata-only import: the book lands on the shelf immediately and its
     * first chapter streams in behind it, so a slow source never reads as a
     * hang and the shelf entry is never an unreadable empty file.
     */
    fun importMetadataOnly() {
        val entry = _state.value.findOpenBook() ?: return
        if (_state.value.chapterBusyIndex != null) return
        chapterJob?.cancel()
        chapterJob = viewModelScope.launch {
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

            if (_state.value.detailChapters.isEmpty()) return@launch
            downloadChapters(entry, listOf(0))
        }
    }

    /** Downloads one chapter and leaves the reader alone. */
    fun downloadChapter(index: Int) {
        val entry = _state.value.findOpenBook() ?: return
        if (_state.value.chapterBusyIndex != null) return
        chapterJob?.cancel()
        chapterJob = viewModelScope.launch { downloadChapters(entry, listOf(index)) }
    }

    /** Downloads every listed chapter that is not already on disk. */
    fun downloadAllChapters() {
        val entry = _state.value.findOpenBook() ?: return
        if (_state.value.chapterBusyIndex != null) return
        val missing = _state.value.detailChapters
            .map { it.index }
            .filterNot { it in _state.value.downloadedPositions }
        if (missing.isEmpty()) return
        chapterJob?.cancel()
        chapterJob = viewModelScope.launch { downloadChapters(entry, missing) }
    }

    /**
     * Opens a chapter, downloading it first if it is not already here.
     *
     * Reading chapter 40 used to fetch chapters 1..40 in sequence, because the
     * file was append-only and progress was a single high-water mark. Chapters
     * now have their own files, so only what was asked for is fetched.
     */
    fun readChapter(index: Int) {
        val entry = _state.value.findOpenBook() ?: return
        if (_state.value.chapterBusyIndex != null) return
        chapterJob?.cancel()
        chapterJob = viewModelScope.launch {
            val bookId = ensureImported(entry) ?: return@launch
            if (index !in _state.value.downloadedPositions) {
                if (!downloadChapters(entry, listOf(index))) return@launch
            }
            LibraryScreen.refreshListChannel.trySend(0)
            // The reader indexes a TXT by line, not by chapter, so "open
            // chapter 40" is the line it starts on: every line of every
            // downloaded chapter before it. Passing the chapter number here
            // simply scrolled to paragraph 40 of the book.
            _effects.emit(
                OnlineEffect.OpenBook(
                    bookId = bookId,
                    readerIndex = chapterDao.readerIndexOf(entry.key, index)
                )
            )
        }
    }

    /**
     * The library id of [entry], importing it if this is its first chapter.
     *
     * Deliberately keyed off the book's own metadata rather than
     * [OnlineState.importedBookId]: a catalog row can be downloaded while a
     * DIFFERENT book's detail sheet is open, and trusting the open sheet's id
     * there would append one book's chapters to another book's file.
     */
    private suspend fun ensureImported(entry: OnlineBookUi): Int? {
        val known = importer.importedBookIdFor(entry.book.remoteId)
        val bookId = known
            ?: importer.importMetadataOnly(entry.book, entry.book.coverUrl).getOrNull()
        if (bookId == null) {
            _effects.emit(OnlineEffect.ChapterFailed)
            return null
        }
        _state.update {
            it.copy(
                importedKeys = it.importedKeys + entry.key,
                importedBookId = if (it.openDetailKey == entry.key) bookId else it.importedBookId
            )
        }
        if (known == null) LibraryScreen.refreshListChannel.trySend(0)
        return bookId
    }

    /**
     * Fetches [positions], writes each chapter's own file, records it, and
     * rebuilds the library TXT.
     *
     * State is committed per chapter rather than per batch: a download that
     * fails at chapter 30 of 100 leaves 29 chapters marked, readable and
     * visibly ticked, instead of losing the lot.
     */
    private suspend fun downloadChapters(entry: OnlineBookUi, positions: List<Int>): Boolean {
        val key = entry.key
        val remoteId = entry.book.remoteId
        if (ensureImported(entry) == null) return false
        _state.update { it.copy(downloadingPositions = positions.toSet()) }
        var wrote = false
        var failed = false
        try {
            for (position in positions) {
                val chapter = _state.value.detailChapters.firstOrNull { it.index == position }
                    ?: chapterDao.forBook(key).firstOrNull { it.position == position }
                        ?.let {
                            com.skald.domain.model.source.OnlineChapter(it.position, it.title, it.url)
                        }
                    ?: continue
                val url = chapter.url ?: continue
                if (importer.hasChapter(remoteId, position)) {
                    chapterDao.setDownloaded(key, url, true)
                    continue
                }
                _state.update { it.copy(chapterBusyIndex = position) }
                val content = try {
                    withTimeout(CHAPTER_FETCH_TIMEOUT_MS) {
                        repository.chapterContent(entry.book, chapter)
                    }.getOrElse { failed = true; break }
                } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                    failed = true
                    break
                }
                val lines = importer.saveChapter(remoteId, position, chapter.title, content)
                    .getOrElse { failed = true; break }
                chapterDao.markDownloaded(key, url, lines)
                wrote = true
                val downloaded = chapterDao.downloadedForBook(key).map { it.position }
                importer.materialize(remoteId, downloaded, appendedOnly = position)
                _state.update { it.copy(downloadedPositions = downloaded.toSet()) }
            }
        } finally {
            _state.update {
                it.copy(chapterBusyIndex = null, downloadingPositions = emptySet())
            }
        }
        if (wrote) LibraryScreen.refreshListChannel.trySend(0)
        if (failed) _effects.emit(OnlineEffect.ChapterFailed)
        return !failed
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
            _state.update {
                it.copy(
                    loading = true,
                    books = emptyList(),
                    error = false,
                    errorFromPinnedSearch = false
                )
            }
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

    /**
     * "Download all" from a catalog row: every chapter, through the same path
     * a single chapter takes.
     *
     * It used to call a separate whole-novel import that wrote one big TXT and
     * recorded nothing — which is why a finished download showed every chapter
     * as still online, and why opening its chapter list afterwards overwrote
     * the file with an empty one. There is now a single download path, so
     * there is a single place for the state to be written.
     */
    fun download(book: OnlineBook) {
        if (_state.value.downloadingKey != null) return
        val key = "${book.sourceId}:${book.remoteId}"
        val entry = OnlineBookUi(book)

        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            _state.update { it.copy(downloadingKey = key, downloadProgress = 0f) }
            try {
                val chapters = chapterDao.forBook(key).ifEmpty {
                    val remote = repository.chapters(book).getOrElse {
                        _state.update { st -> st.copy(downloadingKey = null) }
                        _effects.emit(OnlineEffect.DownloadFailed)
                        return@launch
                    }
                    chapterDao.upsertKeepingDownloads(
                        remote.mapIndexedNotNull { position, chapter ->
                            val url = chapter.url ?: return@mapIndexedNotNull null
                            com.skald.data.local.dto.OnlineChapterEntity(
                                bookKey = key,
                                position = position,
                                title = chapter.title,
                                url = url
                            )
                        }
                    )
                    chapterDao.forBook(key)
                }
                if (chapters.isEmpty()) {
                    _state.update { it.copy(downloadingKey = null) }
                    _effects.emit(OnlineEffect.DownloadFailed)
                    return@launch
                }
                if (ensureImported(entry) == null) {
                    _state.update { it.copy(downloadingKey = null) }
                    return@launch
                }

                val remoteId = book.remoteId
                var done = 0
                var any = false
                for (row in chapters) {
                    if (!importer.hasChapter(remoteId, row.position)) {
                        val content = try {
                            withTimeout(CHAPTER_FETCH_TIMEOUT_MS) {
                                repository.chapterContent(
                                    book,
                                    com.skald.domain.model.source.OnlineChapter(
                                        row.position, row.title, row.url
                                    )
                                )
                            }.getOrNull()
                        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                            null
                        }
                        // One dead chapter must not abandon the other 900:
                        // skip it, leave it unticked, and carry on.
                        if (content != null) {
                            val lines = importer
                                .saveChapter(remoteId, row.position, row.title, content)
                                .getOrDefault(0)
                            chapterDao.markDownloaded(key, row.url, lines)
                            any = true
                        }
                    } else {
                        chapterDao.setDownloaded(key, row.url, true)
                        any = true
                    }
                    done++
                    _state.update { it.copy(downloadProgress = done.toFloat() / chapters.size) }
                }

                val downloaded = chapterDao.downloadedForBook(key).map { it.position }
                importer.materialize(remoteId, downloaded)
                _state.update {
                    it.copy(
                        downloadingKey = null,
                        importedKeys = it.importedKeys + key,
                        downloadedPositions =
                            if (it.openDetailKey == key) downloaded.toSet() else it.downloadedPositions
                    )
                }
                LibraryScreen.refreshListChannel.trySend(0)
                if (any) _effects.emit(OnlineEffect.AddedToLibrary)
                else _effects.emit(OnlineEffect.DownloadFailed)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(downloadingKey = null) }
                _effects.emit(OnlineEffect.DownloadFailed)
            }
        }
    }

    private suspend fun fetchPopular() {
        val source = _state.value.source
        if (source.isEmpty()) return
        _state.update { it.copy(loading = true, error = false, errorFromPinnedSearch = false) }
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
        _state.update { it.copy(loading = true, error = false, errorFromPinnedSearch = false) }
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
                        error = false,
                        errorFromPinnedSearch = false
                    )
                },
                onFailure = {
                    // A dead pinned sweep and a dead single catalog want
                    // different advice; searches are the only fetches that
                    // can ever span more than one catalog.
                    current.copy(
                        books = emptyList(),
                        loading = false,
                        error = true,
                        errorFromPinnedSearch = query.isNotEmpty() && current.searchScope().size > 1
                    )
                }
            )
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 300L
        const val MAX_RECOMMENDED_GENRES = 3
    }
}
