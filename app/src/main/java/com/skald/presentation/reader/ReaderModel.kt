/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.reader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.skald.R
import com.skald.core.helpers.coerceAndPreventNaN
import com.skald.core.ui.UIText
import com.skald.data.recap.RecapGenerator
import com.skald.data.search.NovelRagService
import com.skald.data.tts.TtsPreferences
import com.skald.domain.model.analysis.Highlight
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.model.reader.ReaderText.Chapter
import com.skald.domain.repository.AnalysisRepository
import com.skald.domain.use_case.book.GetBookUseCase
import com.skald.domain.use_case.book.GetChapterProgressUseCase
import com.skald.domain.use_case.book.GetTextUseCase
import com.skald.domain.use_case.book.UpdateBookProgressUseCase
import com.skald.domain.use_case.history.GetHistoryForBookUseCase
import com.skald.presentation.history.HistoryScreen
import com.skald.presentation.library.LibraryScreen
import com.skald.presentation.reader.model.Checkpoint
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

@HiltViewModel
class ReaderModel @Inject constructor(
    private val updateBookProgressUseCase: UpdateBookProgressUseCase,
    private val getTextUseCase: GetTextUseCase,
    private val getBookUseCase: GetBookUseCase,
    private val getHistoryForBookUseCase: GetHistoryForBookUseCase,
    private val getChapterProgressUseCase: GetChapterProgressUseCase,
    private val analysisRepository: AnalysisRepository,
    private val ragService: NovelRagService,
    private val recapGenerator: RecapGenerator,
    private val ttsPreferences: TtsPreferences
) : ViewModel() {

    /** The recap being written, so dismissing the sheet stops the model. */
    private var recapJob: Job? = null

    private val mutex = Mutex()

    /**
     * True while the reader is parked at a guessed position that the saved
     * bookmark has not yet been able to correct.
     *
     * A long book streams in chunks, and `isLoading` is cleared as soon as the
     * first chunk is painted so reading can begin immediately. That left a
     * window where the reader sat at a percentage-derived guess — computed
     * against only the prefix parsed so far — while progress saving was
     * already live, so the guess was written straight over the real bookmark.
     * On a book big enough for the window to be wide (an online novel with a
     * thousand-plus chapters), the guess lands near the front, and every
     * reopen dragged the saved position further back toward chapter one.
     *
     * Volatile: written by the parsing coroutine, read by whichever collector
     * is committing progress.
     */
    @Volatile
    private var restoreUnsettled = false

    /**
     * True while the text is still being streamed in. Progress is a fraction
     * of the text's length, so against a partial prefix it is wrong, and
     * reaching the end of the prefix would be saved as 1.0 (finished).
     * [calculateProgress] therefore keeps the stored value until the whole
     * book has arrived.
     */
    @Volatile
    private var textStreaming = false

    private val _state = MutableStateFlow(ReaderState())
    val state = _state.asStateFlow()

    private val _effects = MutableSharedFlow<ReaderEffect>()
    val effects = _effects.asSharedFlow()

    private var scrollJob: Job? = null
    private var highlightsJob: Job? = null

    // Appended to on Main (onEvent) but iterated from Dispatchers.Default
    // (init/clear), so it must tolerate concurrent modification; a
    // copy-on-write list iterates over a snapshot. Finished jobs remove
    // themselves so it doesn't grow for the lifetime of the screen.
    private val eventStack = CopyOnWriteArrayList<Job>()

    fun onEvent(event: ReaderEvent) {
        viewModelScope.launch {
            when (event) {
                is ReaderEvent.OnLoadText -> {
                    withContext(Dispatchers.Default) {
                        // Chapters (or, for chapter-less formats, chunks) stream in
                        // one at a time so the reader can render — and, once the
                        // requested/saved position is within what's loaded so far,
                        // scroll to it — without waiting for the whole book to be
                        // parsed. Parsing of the remaining chapters keeps going in
                        // the background after that first render.
                        var receivedAny = false
                        var announcedOpen = false
                        var restored = false

                        // Set when the first chunk was painted at a progress-derived
                        // approximation of the saved position; holds that index so a
                        // later exact re-snap only happens if the user hasn't moved.
                        var provisionalIndex = -1
                        restoreUnsettled = false
                        textStreaming = true

                        // onCompletion also runs on cancellation, so the flag can't stay stuck.
                        getTextUseCase.stream(_state.value.book.id).onCompletion {
                            textStreaming = false
                        }.collect { chunk ->
                            ensureActive()
                            if (chunk.isEmpty()) return@collect
                            receivedAny = true

                            if (!announcedOpen) {
                                announcedOpen = true
                                _effects.emit(ReaderEffect.OnSystemBarsVisibility(show = null))

                                val lastOpened = getHistoryForBookUseCase(_state.value.book.id)?.time
                                _state.update {
                                    it.copy(
                                        showMenu = false,
                                        book = it.book.copy(lastOpened = lastOpened)
                                    )
                                }
                            }

                            _state.update { it.copy(text = chunk) }
                            ensureActive()

                            if (!restored) {
                                val requested = _state.value.startReaderIndex
                                    .takeIf { it >= 0 }
                                // Use scrollIndex as the true target; don't filter by current chunk.
                                // If it's not yet parsed, we'll wait for it to appear rather than
                                // guessing from percentage (which is wrong for partially parsed books).
                                val savedIndex = _state.value.book.scrollIndex
                                    .takeIf { it > 0 }
                                    .takeIf { it in chunk.indices }

                                when {
                                    // Explicit jump (chapter list / search hit)
                                    // that is already parsed: land exactly.
                                    requested != null && requested in chunk.indices -> {
                                        _state.value.listState.requestScrollToItem(
                                            index = requested,
                                            scrollOffset = 0
                                        )
                                        _state.update {
                                            val (chapter, chapterProgress) =
                                                getChapterProgressUseCase(requested, it.text)
                                            it.copy(
                                                currentChapter = chapter,
                                                currentChapterProgress = chapterProgress,
                                                isLoading = false,
                                                errorMessage = null,
                                                startReaderIndex = -1
                                            )
                                        }
                                        restored = true
                                    }

                                    // Saved position already parsed: exact restore.
                                    // Only without a still-pending explicit jump,
                                    // which must keep waiting for its own index.
                                    requested == null && savedIndex != null -> {
                                        _state.value.listState.requestScrollToItem(
                                            index = savedIndex,
                                            scrollOffset = _state.value.book.scrollOffset
                                        )
                                        _state.update {
                                            val (chapter, chapterProgress) =
                                                getChapterProgressUseCase(savedIndex, it.text)
                                            it.copy(
                                                currentChapter = chapter,
                                                currentChapterProgress = chapterProgress,
                                                isLoading = false,
                                                errorMessage = null,
                                                startReaderIndex = -1
                                            )
                                        }
                                        restored = true
                                    }

                                    // Have a saved scrollIndex (>0) but it's not yet parsed.
                                    // Don't guess from percentage — wait for the exact index to appear.
                                    requested == null && _state.value.book.scrollIndex > 0 && savedIndex == null -> {
                                        restored = false
                                    }

                                    // Continue-reading deep into the book with NO saved position
                                    // (first time opening, or progress was reset): land on the
                                    // saved PERCENTAGE of whatever prefix exists and start
                                    // reading instantly; the exact paragraph snap follows once
                                    // its chunk arrives. Never taken while an explicit jump
                                    // target is still pending — that keeps its gated, exact-landing behavior.
                                    requested == null -> {
                                        val progress = _state.value.book.progress
                                            .takeUnless { it.isNaN() }
                                            ?.coerceIn(0f, 1f)
                                            ?: 0f
                                        provisionalIndex = (progress * chunk.lastIndex)
                                            .roundToInt()
                                            .coerceIn(0, chunk.lastIndex)
                                        // This index is a guess against however
                                        // little text has streamed so far, so the
                                        // saved bookmark must not be overwritten
                                        // with it — see [restoreUnsettled].
                                        restoreUnsettled = true
                                        _state.value.listState.requestScrollToItem(
                                            index = provisionalIndex,
                                            scrollOffset = 0
                                        )
                                        _state.update {
                                            val (chapter, chapterProgress) =
                                                getChapterProgressUseCase(provisionalIndex, it.text)
                                            it.copy(
                                                currentChapter = chapter,
                                                currentChapterProgress = chapterProgress,
                                                isLoading = false,
                                                errorMessage = null
                                            )
                                        }
                                        restored = true
                                    }
                                }
                            } else if ((provisionalIndex != -1 || _state.value.book.scrollIndex > 0) &&
                                _state.value.book.scrollIndex in chunk.indices
                            ) {
                                // Exact paragraph finally available. Re-snap only
                                // while the user still sits at the provisional
                                // spot; any manual scroll cancels the correction.
                                val stillThere = provisionalIndex != -1 &&
                                    _state.value.listState.firstVisibleItemIndex == provisionalIndex &&
                                        _state.value.listState.firstVisibleItemScrollOffset == 0
                                val exact = _state.value.book.scrollIndex
                                if ((stillThere || provisionalIndex == -1) && exact != provisionalIndex) {
                                    _state.value.listState.requestScrollToItem(
                                        index = exact,
                                        scrollOffset = _state.value.book.scrollOffset
                                    )
                                    _state.update {
                                        val (chapter, chapterProgress) =
                                            getChapterProgressUseCase(exact, it.text)
                                        it.copy(
                                            currentChapter = chapter,
                                            currentChapterProgress = chapterProgress
                                        )
                                    }
                                }
                                if (stillThere || exact == provisionalIndex || provisionalIndex == -1) {
                                    provisionalIndex = -1
                                    restoreUnsettled = false
                                }
                            }
                        }

                        // Parsing is done, so no better index is coming: whatever
                        // the reader is looking at now is a real position again.
                        // Without this, a reader who scrolled away mid-load (which
                        // cancels the exact re-snap) would never save progress at
                        // all for the rest of the session.
                        restoreUnsettled = false

                        ensureActive()

                        if (!receivedAny) {
                            _state.update {
                                it.copy(
                                    isLoading = false,
                                    errorMessage = UIText.StringResource(
                                        resId = R.string.error_could_not_get_text
                                    )
                                )
                            }
                            _effects.emit(ReaderEffect.OnSystemBarsVisibility(show = true))
                            return@withContext
                        }

                        // Saved index never showed up in any chunk (e.g. stale
                        // progress on a shorter re-import): preserve the saved
                        // percentage against the new content instead of jumping to
                        // the end of the book.
                        if (!restored) {
                            val text = _state.value.text
                            val index = if (text.isEmpty()) 0 else {
                                (((_state.value.book.progress
                                    .takeUnless { it.isNaN() }
                                    ?.coerceIn(0f, 1f)
                                    ?: 0f) * text.lastIndex)
                                    .roundToInt())
                                    .coerceIn(0, text.lastIndex)
                            }
                            _state.value.listState.requestScrollToItem(index = index, scrollOffset = 0)
                            _state.update {
                                val (currentChapter, currentChapterProgress) =
                                    getChapterProgressUseCase(index, it.text)
                                it.copy(
                                    currentChapter = currentChapter,
                                    currentChapterProgress = currentChapterProgress,
                                    isLoading = false,
                                    errorMessage = null,
                                    startReaderIndex = -1
                                )
                            }
                        }

                        saveProgress()

                        LibraryScreen.refreshListChannel.trySend(0)
                        HistoryScreen.refreshListChannel.trySend(0)

                        offerRecapIfReturning()

                        // Display filter plugins (cleanup, glossary) are slow on a whole
                        // book, so they run after the raw text is up: filtered paragraphs
                        // swap in as they finish, nearest the reading position first. The
                        // item count never changes, so positions and progress stay valid.
                        val parsed = _state.value.text
                        getTextUseCase.filterUpdates(
                            _state.value.book.id, parsed, _state.value.listState.firstVisibleItemIndex
                        ).collect { filtered ->
                            _state.update { if (it.text.size == filtered.size) it.copy(text = filtered) else it }
                        }
                    }
                }

                is ReaderEvent.OnRestoreScroll -> {
                    snapshotFlow { _state.value.listState.layoutInfo.totalItemsCount }.first { it > 0 }

                    // Opened at a chapter or a search result: land there rather
                    // than at the saved position, which is what the user asked
                    // for by tapping it.
                    val requested = _state.value.startReaderIndex
                        .takeIf { it in _state.value.text.indices }
                    val index = requested ?: _state.value.book.scrollIndex

                    _state.value.listState.requestScrollToItem(
                        index = index,
                        scrollOffset = if (requested != null) 0 else _state.value.book.scrollOffset
                    )

                    _state.update {
                        val (currentChapter, currentChapterProgress) = getChapterProgressUseCase(
                            index,
                            it.text
                        )
                        it.copy(
                            currentChapter = currentChapter,
                            currentChapterProgress = currentChapterProgress,
                            isLoading = false,
                            errorMessage = null,
                            startReaderIndex = -1
                        )
                    }
                }

                is ReaderEvent.OnMenuVisibility -> {
                    withContext(Dispatchers.Default) {
                        if (_state.value.lockMenu) return@withContext

                        _effects.emit(
                            ReaderEffect.OnSystemBarsVisibility(
                                show = if (event.show) true
                                else null
                            )
                        )

                        if (event.saveCheckpoint && event.show) {
                            val checkpoints = _state.value.checkpoints.toMutableList()
                            checkpoints.removeIf {
                                it.index == _state.value.listState.firstVisibleItemIndex
                            }
                            checkpoints.add(
                                Checkpoint(
                                    _state.value.listState.firstVisibleItemIndex,
                                    _state.value.listState.firstVisibleItemScrollOffset
                                )
                            )

                            _state.update {
                                it.copy(checkpoints = checkpoints)
                            }
                        }

                        _state.update {
                            it.copy(showMenu = event.show)
                        }
                    }
                }

                is ReaderEvent.OnChangeProgress -> {
                    withContext(Dispatchers.Default) {
                        // Same rule as commitProgress: the current position is
                        // still a guess, so it must not replace the saved one.
                        if (restoreUnsettled) return@withContext

                        _state.update {
                            it.copy(
                                book = it.book.copy(
                                    progress = event.progress,
                                    scrollIndex = event.firstVisibleItemIndex,
                                    scrollOffset = event.firstVisibleItemOffset
                                )
                            )
                        }

                        saveProgress()

                        LibraryScreen.refreshListChannel.trySend(300)
                        HistoryScreen.refreshListChannel.trySend(300)
                    }
                }

                is ReaderEvent.OnUpdateChapter -> {
                    _state.update {
                        val (currentChapter, currentChapterProgress) = getChapterProgressUseCase(
                            event.index,
                            _state.value.text
                        )
                        it.copy(
                            currentChapter = currentChapter,
                            currentChapterProgress = currentChapterProgress
                        )
                    }
                }

                is ReaderEvent.OnScrollToChapter -> {
                    withContext(Dispatchers.Default) {
                        val chapterIndex = _state.value.text
                            .indexOfFirst {
                                it is Chapter && it.id == event.chapter.id
                            }
                            .takeIf { it != -1 }
                        if (chapterIndex == null) return@withContext

                        _state.value.listState.requestScrollToItem(
                            index = chapterIndex,
                            scrollOffset = 0
                        )

                        onEvent(ReaderEvent.OnUpdateChapter(chapterIndex))
                        onEvent(
                            ReaderEvent.OnChangeProgress(
                                progress = calculateProgress(chapterIndex),
                                firstVisibleItemIndex = chapterIndex,
                                firstVisibleItemOffset = 0
                            )
                        )
                    }
                }

                is ReaderEvent.OnScroll -> {
                    scrollJob?.cancel()
                    scrollJob = viewModelScope.launch(Dispatchers.IO) {
                        delay(300)

                        if (_state.value.text.isEmpty()) return@launch

                        val scrollTo = (_state.value.text.lastIndex * event.progress).roundToInt()
                            .coerceIn(0, _state.value.text.lastIndex)

                        _state.value.listState.requestScrollToItem(
                            index = scrollTo,
                            scrollOffset = 0
                        )

                        onEvent(ReaderEvent.OnUpdateChapter(scrollTo))
                    }
                }

                is ReaderEvent.OnRestoreCheckpoint -> {
                    withContext(Dispatchers.Default) {
                        _state.update {
                            val checkpoints = it.checkpoints.toMutableList()
                            if (checkpoints.size > 1) checkpoints.remove(event.checkpoint)

                            it.copy(
                                checkpoints = checkpoints
                            )
                        }

                        _state.value.listState.requestScrollToItem(
                            index = event.checkpoint.index,
                            scrollOffset = event.checkpoint.offset
                        )

                        onEvent(ReaderEvent.OnUpdateChapter(event.checkpoint.index))
                        onEvent(
                            ReaderEvent.OnChangeProgress(
                                progress = calculateProgress(event.checkpoint.index),
                                firstVisibleItemIndex = event.checkpoint.index,
                                firstVisibleItemOffset = event.checkpoint.offset,
                            )
                        )
                    }
                }

                is ReaderEvent.OnLeave -> {
                    _state.update {
                        it.copy(
                            lockMenu = true
                        )
                    }
                    recapGenerator.markRead(_state.value.book.id)

                    // Was `!= null`, which meant the final position was saved
                    // only when the book had *failed* to load — i.e. never for a
                    // book actually being read. Leaving the reader now persists
                    // the position, as the other three guards always intended.
                    // Backing out mid-load leaves the reader on a guessed spot
                    // ([restoreUnsettled]); saving it would overwrite the real bookmark.
                    if (
                        !_state.value.isLoading &&
                        !restoreUnsettled &&
                        _state.value.listState.layoutInfo.totalItemsCount > 0 &&
                        _state.value.text.isNotEmpty() &&
                        _state.value.errorMessage == null
                    ) {
                        _state.update {
                            it.copy(
                                book = it.book.copy(
                                    progress = calculateProgress(),
                                    scrollIndex = _state.value.listState.firstVisibleItemIndex,
                                    scrollOffset = _state.value.listState.firstVisibleItemScrollOffset
                                )
                            )
                        }

                        saveProgress()

                        LibraryScreen.refreshListChannel.trySend(0)
                        HistoryScreen.refreshListChannel.trySend(0)
                    }

                    _effects.emit(
                        ReaderEffect.OnSystemBarsVisibility(
                            show = true
                        )
                    )
                    _effects.emit(ReaderEffect.OnResetBrightness)
                    event.navigate()
                }

                is ReaderEvent.OnOpenTranslator -> {
                    _effects.emit(
                        ReaderEffect.OnOpenTranslator(
                            textToTranslate = event.textToTranslate,
                            translateWholeParagraph = event.translateWholeParagraph
                        )
                    )
                }

                is ReaderEvent.OnOpenShareApp -> {
                    _effects.emit(
                        ReaderEffect.OnOpenShareApp(
                            textToShare = event.textToShare
                        )
                    )
                }

                is ReaderEvent.OnOpenWebBrowser -> {
                    _effects.emit(
                        ReaderEffect.OnOpenWebBrowser(
                            textToSearch = event.textToSearch
                        )
                    )
                }

                is ReaderEvent.OnOpenDictionary -> {
                    _effects.emit(
                        ReaderEffect.OnOpenDictionary(
                            textToDefine = event.textToDefine
                        )
                    )
                }

                is ReaderEvent.OnShowSettingsBottomSheet -> {
                    _state.update {
                        it.copy(
                            bottomSheet = ReaderScreen.SETTINGS_BOTTOM_SHEET,
                            drawer = null
                        )
                    }
                }

                is ReaderEvent.OnDismissBottomSheet -> {
                    _state.update {
                        it.copy(
                            bottomSheet = null
                        )
                    }
                }

                is ReaderEvent.OnShowChaptersDrawer -> {
                    _state.update {
                        it.copy(
                            drawer = ReaderScreen.CHAPTERS_DRAWER,
                            bottomSheet = null
                        )
                    }
                }

                is ReaderEvent.OnDismissDrawer -> {
                    _state.update {
                        it.copy(
                            drawer = null
                        )
                    }
                }

                is ReaderEvent.OnNavigateBack -> {
                    _effects.emit(ReaderEffect.OnNavigateBack)
                }

                is ReaderEvent.OnNavigateToBookInfo -> {
                    _effects.emit(ReaderEffect.OnNavigateToBookInfo(event.changePath))
                }

                is ReaderEvent.OnHighlightSelection -> {
                    withContext(Dispatchers.Default) {
                        val highlight = locateSelection(event.selectedText) ?: return@withContext
                        analysisRepository.saveHighlight(
                            highlight.copy(style = event.style, isQuote = event.asQuote)
                        )
                    }
                }

                is ReaderEvent.OnAskAiAboutSelection -> {
                    _state.update {
                        it.copy(
                            askAi = AskAiState(
                                passage = event.selectedText,
                                available = ragService.isAvailable()
                            )
                        )
                    }
                }

                is ReaderEvent.OnAskAiQuestion -> {
                    val passage = _state.value.askAi?.passage ?: return@launch
                    _state.update {
                        it.copy(
                            askAi = it.askAi?.copy(
                                question = event.question,
                                loading = true,
                                answer = null
                            )
                        )
                    }

                    withContext(Dispatchers.Default) {
                        // The selected passage is prepended to the question so the
                        // retriever pulls in what surrounds it, and the model is
                        // answering about this passage rather than the whole book.
                        val answer = ragService.ask(
                            bookId = _state.value.book.id,
                            bookTitle = _state.value.book.title,
                            question = "${event.question}\n\nPassage: $passage"
                        )
                        _state.update {
                            it.copy(
                                askAi = it.askAi?.copy(
                                    answer = answer.answer,
                                    loading = false
                                )
                            )
                        }
                    }
                }

                is ReaderEvent.OnDismissAskAi -> {
                    _state.update { it.copy(askAi = null) }
                }

                is ReaderEvent.OnShowRecap -> {
                    startRecap(event.position, daysAway = null)
                }

                is ReaderEvent.OnDismissRecap -> {
                    recapJob?.cancel()
                    _state.update { it.copy(recap = null) }
                }

                is ReaderEvent.OnSearchSelection -> {
                    _effects.emit(ReaderEffect.OnNavigateToNovelSearch(event.selectedText))
                }

                is ReaderEvent.OnShowHighlight -> {
                    _state.update { it.copy(activeHighlight = event.highlight) }
                }

                is ReaderEvent.OnDismissHighlight -> {
                    _state.update { it.copy(activeHighlight = null) }
                }

                is ReaderEvent.OnDeleteHighlight -> {
                    analysisRepository.deleteHighlight(event.id)
                    _state.update { it.copy(activeHighlight = null) }
                }

                is ReaderEvent.OnUpdateHighlight -> {
                    analysisRepository.saveHighlight(event.highlight)
                    _state.update { it.copy(activeHighlight = null) }
                }
            }
        }.also { job ->
            eventStack.add(job)
            job.invokeOnCompletion { eventStack.remove(job) }
        }
    }

    /**
     * Opens the "Previously on…" sheet when the reader comes back to this book
     * after [RECAP_AWAY_MS] or more, and records this visit either way. Only
     * offered past the opening pages — there is nothing to recap at the start.
     */
    private suspend fun offerRecapIfReturning() {
        val bookId = _state.value.book.id
        val lastRead = recapGenerator.lastReadAt(bookId)
        val now = System.currentTimeMillis()
        recapGenerator.markRead(bookId, now)

        val away = lastRead?.let { now - it } ?: return
        if (away < RECAP_AWAY_MS) return
        if (!ttsPreferences.offerRecap.first()) return
        val position = _state.value.book.scrollIndex
        if (position < RECAP_MIN_POSITION) return

        startRecap(position, daysAway = (away / DAY_MS).toInt())
    }

    private suspend fun startRecap(position: Int, daysAway: Int?) {
        recapJob?.cancel()
        _state.update { it.copy(recap = RecapState(position = position, daysAway = daysAway)) }
        recapJob = viewModelScope.launch {
            val book = _state.value.book
            val recap = runCatching {
                recapGenerator.recap(book.id, book.title, _state.value.text, position)
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            _state.update { state ->
                // The sheet may have been dismissed, or reopened elsewhere,
                // while the model was writing.
                if (state.recap?.position != position) state
                else state.copy(recap = state.recap.copy(loading = false, recap = recap))
            }
        }
    }

    fun init(bookId: Int, startReaderIndex: Int = -1) {
        viewModelScope.launch(Dispatchers.Default) {
            val book = getBookUseCase(bookId)

            if (book == null) {
                _effects.emit(ReaderEffect.OnNavigateBack)
                return@launch
            }

            clear()

            _state.update {
                ReaderState(
                    book = book,
                    // Honoured once, by OnRestoreScroll, and then forgotten so a
                    // later restore does not drag the reader back to it.
                    startReaderIndex = startReaderIndex
                )
            }

            onEvent(ReaderEvent.OnLoadText)
        }

        highlightsJob?.cancel()
        highlightsJob = viewModelScope.launch(Dispatchers.Default) {
            analysisRepository.observeHighlights(bookId).collectLatest { highlights ->
                _state.update { it.copy(highlights = highlights) }
            }
        }
    }

    fun clearAsync() {
        viewModelScope.launch {
            eventStack.forEach { job ->
                job.cancel()
            }
            _state.update { ReaderState() }
        }
    }

    suspend fun clear() {
        // Snapshot: new events may be appended while we wait on the joins.
        eventStack.toList().forEach { job ->
            job.cancel()
            job.join()
        }
        _state.update { ReaderState() }
    }

    /**
     * Continuous mode's position source: the scrolling list itself.
     *
     * The `totalItemsCount == 0` guard is load-bearing beyond "not laid out
     * yet". In PAGINATED mode this list is never composed at all, so it sits
     * at index 0 forever — without the guard this collector would write a 0%
     * position over whatever the pager is actually showing.
     */
    @OptIn(FlowPreview::class)
    suspend fun updateProgress(listState: LazyListState) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.distinctUntilChanged().debounce(300).collectLatest { (index, offset) ->
            if (listState.layoutInfo.totalItemsCount == 0) return@collectLatest
            commitProgress(index, offset)
        }
    }

    /**
     * Persist "the reader is at [index]", whichever mode put it there.
     *
     * Split out from [updateProgress] because paginated reading has no list
     * state to observe — its position lives in the pager, and progress,
     * checkpoints and chapter tracking were all silently dead there.
     */
    suspend fun commitProgress(index: Int, offset: Int = 0) {
        if (
            _state.value.isLoading ||
            restoreUnsettled ||
            _state.value.text.isEmpty() ||
            _state.value.errorMessage != null
        ) return

        val progress = calculateProgress(index)
        val (currentChapter, currentChapterProgress) = getChapterProgressUseCase(
            index = index,
            text = _state.value.text
        )

        _state.update {
            it.copy(
                book = it.book.copy(
                    progress = progress,
                    scrollIndex = index,
                    scrollOffset = offset
                ),
                currentChapter = currentChapter,
                currentChapterProgress = currentChapterProgress
            )
        }

        saveProgress()

        LibraryScreen.refreshListChannel.trySend(0)
        HistoryScreen.refreshListChannel.trySend(0)
    }

    /** Writes just the position columns of the current book, see [UpdateBookProgressUseCase]. */
    private suspend fun saveProgress() {
        val book = _state.value.book
        updateBookProgressUseCase(
            bookId = book.id,
            progress = book.progress,
            scrollIndex = book.scrollIndex,
            scrollOffset = book.scrollOffset
        )
    }

    fun findChapterIndexAndLength(index: Int): Pair<Int, Int> {
        val (chapter, _) = getChapterProgressUseCase(index = index, text = _state.value.text)
        return chapter?.let { chapter ->
            val text = _state.value.text
            val startIndex = text
                .indexOf(chapter)
                .coerceIn(0, text.lastIndex)
            // Single forward scan — indexOfFirst { ... indexOf(it) ... } was
            // quadratic in the book's size and ran on every recomposition.
            val endIndex = run {
                var found = text.size
                for (i in startIndex + 1 until text.size) {
                    if (text[i] is Chapter) {
                        found = i
                        break
                    }
                }
                found
            }

            val currentIndexInChapter = (index - startIndex).coerceAtLeast(1)
            val chapterLength = endIndex - (startIndex + 1)
            currentIndexInChapter to chapterLength
        } ?: (-1 to -1)
    }

    /**
     * Turns a selected string back into a position in the book.
     *
     * Compose hands out the selected text and nothing else — no paragraph, no
     * offsets — so the anchor has to be recovered by finding the text again. The
     * search starts at the paragraph the reader is looking at and widens from
     * there, because a sentence that appears twice in a novel should resolve to
     * the copy on screen, not the first one in chapter one. Storing offsets rather
     * than the text itself is what makes the highlight survive being re-rendered.
     */
    private fun locateSelection(selectedText: String): Highlight? {
        val selection = selectedText.trim()
        if (selection.isEmpty()) return null

        val text = _state.value.text
        if (text.isEmpty()) return null

        // A multi-paragraph selection arrives as lines joined by newlines.
        val lines = selection.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        val anchor = _state.value.listState.firstVisibleItemIndex
        val startIndex = findParagraph(text, lines.first(), anchor) ?: return null
        val startParagraph = (text[startIndex] as? ReaderText.Text)?.line?.text ?: return null
        val startInParagraph = startParagraph.indexOf(lines.first()).coerceAtLeast(0)

        val endIndex = if (lines.size == 1) startIndex
        else findParagraph(text, lines.last(), startIndex) ?: startIndex
        val endParagraph = (text[endIndex] as? ReaderText.Text)?.line?.text ?: startParagraph
        val endInParagraph = if (lines.size == 1) {
            startInParagraph + lines.first().length
        } else {
            (endParagraph.indexOf(lines.last()).coerceAtLeast(0)) + lines.last().length
        }

        return Highlight(
            bookId = _state.value.book.id,
            readerIndex = startIndex,
            endReaderIndex = endIndex,
            startInParagraph = startInParagraph,
            endInParagraph = endInParagraph,
            selectedText = selection
        )
    }

    /** Nearest paragraph to [anchor] that contains [needle], searching outward. */
    private fun findParagraph(text: List<ReaderText>, needle: String, anchor: Int): Int? {
        fun matches(index: Int): Boolean =
            (text.getOrNull(index) as? ReaderText.Text)?.line?.text?.contains(needle) == true

        if (matches(anchor)) return anchor
        for (distance in 1..text.size) {
            val after = anchor + distance
            if (after < text.size && matches(after)) return after
            val before = anchor - distance
            if (before >= 0 && matches(before)) return before
            if (after >= text.size && before < 0) break
        }
        return null
    }

    private fun calculateProgress(firstVisibleItemIndex: Int? = null): Float {
        if (
            _state.value.isLoading ||
            textStreaming ||
            _state.value.listState.layoutInfo.totalItemsCount == 0 ||
            _state.value.text.isEmpty() ||
            _state.value.errorMessage != null
        ) return _state.value.book.progress

        if ((firstVisibleItemIndex ?: _state.value.listState.firstVisibleItemIndex) == 0) return 0f

        // `last()` on an empty list throws, and visibleItemsInfo can be empty for
        // a frame after a jump even though totalItemsCount is not zero.
        val lastVisibleItemIndex = _state.value.listState.layoutInfo.visibleItemsInfo
            .lastOrNull()?.index ?: return _state.value.book.progress
        if (lastVisibleItemIndex >= _state.value.text.lastIndex) return 1f

        return (firstVisibleItemIndex ?: _state.value.listState.firstVisibleItemIndex)
            .div(_state.value.text.lastIndex.toFloat())
            .coerceAndPreventNaN()
    }

    private suspend inline fun <T> MutableStateFlow<T>.update(function: (T) -> T) {
        mutex.withLock {
            coroutineContext.ensureActive()
            this.value = function(this.value)
        }
    }
}

private const val DAY_MS = 24L * 60 * 60 * 1000

/** Away this long and the reader is welcomed back with a recap. */
private const val RECAP_AWAY_MS = 2 * DAY_MS

/** Before this reader index there is too little read to recap. */
private const val RECAP_MIN_POSITION = 10
