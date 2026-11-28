/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader

import android.annotation.SuppressLint
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.skald.ui.common.components.modal_bottom_sheet.ModalBottomSheet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import com.skald.R
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.model.reader.ReaderText.Chapter
import com.skald.presentation.reader.ReaderEvent
import com.skald.ui.reader.narration.ReaderNarrationBar
import com.skald.presentation.reader.model.Checkpoint
import com.skald.presentation.reader.model.ReaderFontThickness
import com.skald.presentation.reader.model.ReaderHorizontalGesture
import com.skald.presentation.reader.model.ReaderReadingMode
import com.skald.presentation.reader.model.ReaderTextAlignment
import com.skald.presentation.settings.SettingsEvent
import com.skald.ui.common.components.common.AnimatedVisibility
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.reader.model.FontWithName
import com.skald.ui.theme.model.HorizontalAlignment

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@OptIn(FlowPreview::class)
@Composable
fun ReaderScaffold(
    book: Book,
    text: List<ReaderText>,
    listState: LazyListState,
    currentChapter: Chapter?,
    nestedScrollConnection: NestedScrollConnection,
    fastColorPresetChange: Boolean,
    perceptionExpander: Boolean,
    perceptionExpanderPadding: Dp,
    perceptionExpanderThickness: Dp,
    horizontalLimiter: Boolean,
    horizontalLimiterHeight: Dp,
    horizontalLimiterVerticalOffset: Float,
    horizontalLimiterRulerThickness: Dp,
    horizontalLimiterRuler: Boolean,
    horizontalLimiterDimming: Float,
    currentChapterProgress: Float,
    isLoading: Boolean,
    checkpoints: List<Checkpoint>,
    showMenu: Boolean,
    lockMenu: Boolean,
    contentPadding: PaddingValues,
    verticalPadding: Dp,
    readingMode: ReaderReadingMode,
    horizontalGesture: ReaderHorizontalGesture,
    horizontalGestureScroll: Float,
    horizontalGestureSensitivity: Dp,
    horizontalGestureAlphaAnim: Boolean,
    horizontalGesturePullAnim: Boolean,
    horizontalGestureDisableScrolling: Boolean,
    highlightedReading: Boolean,
    highlightedReadingThickness: FontWeight,
    highlightedReadingAlpha: Float = 0.18f,
    showProgressChip: Boolean,
    progressPill: Boolean,
    progress: String,
    progressBar: Boolean,
    progressBarPadding: Dp,
    progressBarAlignment: HorizontalAlignment,
    progressBarFontSize: TextUnit,
    paragraphHeight: Dp,
    sidePadding: Dp,
    bottomBarPadding: Dp,
    backgroundColor: Color,
    fontColor: Color,
    images: Boolean,
    imagesCaptions: Boolean,
    imagesCornersRoundness: Dp,
    imagesAlignment: HorizontalAlignment,
    imagesWidth: Float,
    imagesColorEffects: ColorFilter?,
    fontFamily: FontWithName,
    lineHeight: TextUnit,
    fontThickness: ReaderFontThickness,
    fontStyle: FontStyle,
    chapterTitleAlignment: ReaderTextAlignment,
    textAlignment: ReaderTextAlignment,
    horizontalAlignment: Alignment.Horizontal,
    fontSize: TextUnit,
    letterSpacing: TextUnit,
    paragraphIndentation: TextUnit,
    doubleClickTranslation: Boolean,
    highlights: List<com.skald.domain.model.analysis.Highlight>,
    switchColorPreset: (SettingsEvent.OnSwitchColorPreset) -> Unit,
    menuVisibility: (ReaderEvent.OnMenuVisibility) -> Unit,
    leave: (ReaderEvent.OnLeave) -> Unit,
    restoreCheckpoint: (ReaderEvent.OnRestoreCheckpoint) -> Unit,
    scroll: (ReaderEvent.OnScroll) -> Unit,
    changeProgress: (ReaderEvent.OnChangeProgress) -> Unit,
    openShareApp: (ReaderEvent.OnOpenShareApp) -> Unit,
    openWebBrowser: (ReaderEvent.OnOpenWebBrowser) -> Unit,
    openTranslator: (ReaderEvent.OnOpenTranslator) -> Unit,
    openDictionary: (ReaderEvent.OnOpenDictionary) -> Unit,
    highlightSelection: (ReaderEvent.OnHighlightSelection) -> Unit,
    askAiAboutSelection: (ReaderEvent.OnAskAiAboutSelection) -> Unit,
    showRecap: (ReaderEvent.OnShowRecap) -> Unit,
    /**
     * A recap the reader opened by itself on coming back to the book. It shows
     * as a card over the page; recaps asked for from the companion keep the sheet.
     */
    autoRecap: com.skald.presentation.reader.RecapState?,
    dismissRecap: (ReaderEvent.OnDismissRecap) -> Unit,
    searchSelection: (ReaderEvent.OnSearchSelection) -> Unit,
    showHighlight: (ReaderEvent.OnShowHighlight) -> Unit,
    showSettingsBottomSheet: (ReaderEvent.OnShowSettingsBottomSheet) -> Unit,
    showChaptersDrawer: (ReaderEvent.OnShowChaptersDrawer) -> Unit,
    navigateToBookInfo: (ReaderEvent.OnNavigateToBookInfo) -> Unit,
    navigateBack: (ReaderEvent.OnNavigateBack) -> Unit,
    /** Persists the reading position in paginated mode; see the collector below. */
    onProgressIndexChange: suspend (Int) -> Unit
) {
    // What paragraph is being read aloud right now, if any, so the layout can
    // draw a small overlay on it. Collected here — not in the narration bar —
    // so the overlay keeps tracking even when the mini player is hidden.
    val narrationBarModel: com.skald.ui.reader.narration.NarrationBarModel =
        androidx.hilt.navigation.compose.hiltViewModel()
    val narrationState by narrationBarModel.state.collectAsStateWithLifecycle()

    // Paginated mode's position lives in the pager, not the list state, so
    // both are owned here — the layout draws from them and everything that
    // needs "where is the reader right now" reads the same resolved answer.
    val pageStarts = androidx.compose.runtime.remember(text) { chapterPageStarts(text) }
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        pageCount = { pageStarts.size + 1 }
    )
    val paginated = readingMode == ReaderReadingMode.PAGINATED
    // A lambda, not a value: reading firstVisibleItemIndex/currentPage here in
    // the composition body would subscribe this whole scaffold — top bar,
    // bottom bar and the ~60-argument ReaderLayout call — to scroll position,
    // recomposing all of it every time an item boundary is crossed, on the
    // app's hottest path. Every caller only needs the number at click time.
    val currentBlockIndex: () -> Int = {
        if (paginated) pageStartIndex(pagerState.currentPage, pageStarts)
        else listState.firstVisibleItemIndex
    }

    // Not keyed on pageStarts: it is an IntArray, so Compose compares it by
    // identity, and chapterPageStarts() returns a fresh array every time the
    // text grows — which ReaderModel does one chapter at a time while parsing.
    // Restarting re-ran snapshotFlow's initial emission, and since listState
    // is never composed in paginated mode that emission is the frozen restore
    // index, so opening a long book yanked the reader back to its starting
    // page over and over for the whole load. Read the latest array instead.
    val latestPageStarts by androidx.compose.runtime.rememberUpdatedState(pageStarts)
    LaunchedEffect(paginated) {
        if (!paginated) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                val target = pageOfIndex(index, latestPageStarts)
                if (target != pagerState.currentPage) pagerState.scrollToPage(target)
            }
    }

    // Progress, checkpoints and chapter tracking all hang off the reader's
    // position, and in paginated mode that position is the pager's — the
    // list-state collector in ReaderModel is inert here (its list is never
    // composed), so without this the book sat at 0% no matter how far you read.
    // Keyed on `paginated` so switching modes cancels this rather than leaving
    // it writing pages over a scrolling reader.
    LaunchedEffect(paginated) {
        if (!paginated) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .debounce(300)
            .collectLatest { page ->
                val index = pageStartIndex(page, latestPageStarts)
                onProgressIndexChange(index)
                // Keep the list in step with the pager. Paginated progress was
                // committed to the book but never into listState, so switching
                // to Continuous composed at the stale restore index, jumped
                // back, and the first scroll overwrote the saved position —
                // losing however far the reader had got. Safe against a
                // feedback loop: the sync above only scrolls the pager when
                // pageOfIndex lands on a different page, and this index is by
                // construction the start of the page already showing.
                listState.requestScrollToItem(index)
            }
    }

    // Tapping the companion is the reliable way to reach these: the reader's
    // own tap-to-reveal is swallowed by the text's SelectionContainer, so the
    // toolbar could only be summoned by finding blank space to tap.
    var showReaderOptions by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }
    com.skald.presentation.mascot.SetMascotAction(R.string.reader_options) {
        showReaderOptions = true
    }

    // The character tracker widget's output for this book: null while the
    // widget is off or missing, which hides its row and the recap's link.
    val widgets: com.skald.presentation.plugins.PluginWidgetsModel =
        androidx.hilt.navigation.compose.hiltViewModel()
    val characters by androidx.compose.runtime.remember(book.id) { widgets.characters(book.id) }
        .collectAsStateWithLifecycle(initialValue = null)
    var showCharacters by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }
    characters?.let { tracker ->
        if (showCharacters) {
            com.skald.ui.plugins.CharacterTrackerSheet(
                tracker = tracker,
                chapterTitle = currentChapter?.title,
                onDismiss = { showCharacters = false }
            )
        }
    }
    if (showReaderOptions) {
        ReaderOptionsSheet(
            narrating = narrationState.status == com.skald.data.tts.playback.NarrationStatus.PLAYING ||
                narrationState.status == com.skald.data.tts.playback.NarrationStatus.PAUSED,
            onDismiss = { showReaderOptions = false },
            onListen = {
                narrationBarModel.listen(
                    book,
                    text,
                    currentBlockIndex().coerceIn(0, (text.size - 1).coerceAtLeast(0))
                )
            },
            onChapters = { showChaptersDrawer(ReaderEvent.OnShowChaptersDrawer) },
            onRecap = { showRecap(ReaderEvent.OnShowRecap(currentBlockIndex())) },
            onCharacters = characters?.let { { showCharacters = true } },
            onSettings = { showSettingsBottomSheet(ReaderEvent.OnShowSettingsBottomSheet) },
            onToggleToolbar = {
                menuVisibility(
                    ReaderEvent.OnMenuVisibility(show = !showMenu, saveCheckpoint = true)
                )
            }
        )
    }

    // Auto-follow: while narration runs, keep the paragraph being read aloud
    // on screen with a smooth scroll. The user stays in charge — any manual
    // drag pauses following, and it quietly resumes a few seconds after the
    // last touch, so reading ahead never fights the voice for the viewport.
    val narratedBlock = narrationState.readingBlockIndex
    var followReading by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(true)
    }
    var lastUserDragAt by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableLongStateOf(0L)
    }

    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is androidx.compose.foundation.interaction.DragInteraction.Start) {
                followReading = false
                lastUserDragAt = android.os.SystemClock.uptimeMillis()
            }
        }
    }
    // Resume following once the finger has been gone for a while.
    LaunchedEffect(followReading, lastUserDragAt) {
        if (!followReading) {
            kotlinx.coroutines.delay(4_000)
            if (android.os.SystemClock.uptimeMillis() - lastUserDragAt >= 4_000) {
                followReading = true
            }
        }
    }
    LaunchedEffect(narratedBlock, followReading, isLoading, readingMode) {
        if (!followReading || isLoading || narratedBlock < 0 ||
            readingMode != ReaderReadingMode.CONTINUOUS
        ) return@LaunchedEffect

        val visible = listState.layoutInfo.visibleItemsInfo
        val onScreen = visible.any { it.index == narratedBlock }
        // Already visible: leave the viewport alone, the highlight is enough.
        if (onScreen) return@LaunchedEffect

        val first = visible.firstOrNull()?.index ?: return@LaunchedEffect
        val last = visible.lastOrNull()?.index ?: return@LaunchedEffect
        // Scroll minimally toward the narrated block: a little context above,
        // rather than snapping the paragraph hard against the top edge.
        listState.animateScrollToItem(
            index = narratedBlock,
            scrollOffset = if (narratedBlock > last) -140 else 140
        )
    }

    Scaffold(
        Modifier
            .fillMaxSize()
            .nestedScroll(nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            AnimatedVisibility(
                visible = showMenu,
                enter = slideInVertically { -it },
                exit = slideOutVertically { -it }
            ) {
                ReaderTopBar(
                    book = book,
                    currentChapter = currentChapter,
                    progress = progress,
                    showProgressChip = showProgressChip,
                    fastColorPresetChange = fastColorPresetChange,
                    currentChapterProgress = currentChapterProgress,
                    isLoading = isLoading,
                    lockMenu = lockMenu,
                    leave = leave,
                    switchColorPreset = switchColorPreset,
                    showSettingsBottomSheet = showSettingsBottomSheet,
                    showChaptersDrawer = showChaptersDrawer,
                    navigateBack = navigateBack,
                    navigateToBookInfo = navigateToBookInfo
                )
            }
        },
        bottomBar = {
            AnimatedVisibility(
                modifier = Modifier.fillMaxWidth(),
                visible = showMenu,
                enter = slideInVertically { it },
                exit = slideOutVertically { it }
            ) {
                androidx.compose.foundation.layout.Column {
                    // Skald's mini player sits just above the reader's own bar.
                    ReaderNarrationBar(
                        book = book,
                        text = text,
                        startBlockIndex = currentBlockIndex
                    )
                    ReaderBottomBar(
                        book = book,
                        progress = progress,
                        text = text,
                        listState = listState,
                        lockMenu = lockMenu,
                        checkpoints = checkpoints,
                        bottomBarPadding = bottomBarPadding,
                        restoreCheckpoint = restoreCheckpoint,
                        scroll = scroll,
                        changeProgress = changeProgress
                    )
                }
            }
        }
    ) {
        // Published here because this is where the narration model lives; the
        // paragraph composable that consumes it is several layers down.
        androidx.compose.runtime.CompositionLocalProvider(
            com.skald.ui.reader.narration.LocalNarrateFrom provides { readerIndex, charOffset ->
                narrationBarModel.narrateFrom(book, text, readerIndex, charOffset)
            }
        ) {
        ReaderLayout(
            text = text,
            listState = listState,
            pagerState = pagerState,
            pageStarts = pageStarts,
            contentPadding = contentPadding,
            verticalPadding = verticalPadding,
            readingMode = readingMode,
            horizontalGesture = horizontalGesture,
            horizontalGestureScroll = horizontalGestureScroll,
            horizontalGestureSensitivity = horizontalGestureSensitivity,
            horizontalGestureAlphaAnim = horizontalGestureAlphaAnim,
            horizontalGesturePullAnim = horizontalGesturePullAnim,
            horizontalGestureDisableScrolling = horizontalGestureDisableScrolling,
            highlightedReading = highlightedReading,
            highlightedReadingThickness = highlightedReadingThickness,
            highlightedReadingAlpha = highlightedReadingAlpha,
            currentReadingBlockIndex = narrationState.readingBlockIndex,
            progress = progress,
            progressBar = progressBar,
            progressBarPadding = progressBarPadding,
            progressBarAlignment = progressBarAlignment,
            progressBarFontSize = progressBarFontSize,
            paragraphHeight = paragraphHeight,
            progressPill = progressPill,
            sidePadding = sidePadding,
            backgroundColor = backgroundColor,
            fontColor = fontColor,
            images = images,
            imagesCaptions = imagesCaptions,
            imagesCornersRoundness = imagesCornersRoundness,
            imagesAlignment = imagesAlignment,
            imagesWidth = imagesWidth,
            imagesColorEffects = imagesColorEffects,
            fontFamily = fontFamily,
            lineHeight = lineHeight,
            fontThickness = fontThickness,
            fontStyle = fontStyle,
            chapterTitleAlignment = chapterTitleAlignment,
            textAlignment = textAlignment,
            horizontalAlignment = horizontalAlignment,
            fontSize = fontSize,
            letterSpacing = letterSpacing,
            paragraphIndentation = paragraphIndentation,
            doubleClickTranslation = doubleClickTranslation,
            isLoading = isLoading,
            showMenu = showMenu,
            highlights = highlights,
            menuVisibility = menuVisibility,
            openShareApp = openShareApp,
            openWebBrowser = openWebBrowser,
            openTranslator = openTranslator,
            openDictionary = openDictionary,
            highlightSelection = highlightSelection,
            askAiAboutSelection = askAiAboutSelection,
            searchSelection = searchSelection,
            showHighlight = showHighlight
        )

        ReaderPerceptionExpander(
            perceptionExpander = perceptionExpander,
            perceptionExpanderPadding = perceptionExpanderPadding,
            perceptionExpanderThickness = perceptionExpanderThickness,
            perceptionExpanderColor = fontColor
        )

        ReaderHorizontalLimiter(
            horizontalLimiter = horizontalLimiter,
            horizontalLimiterHeight = horizontalLimiterHeight,
            horizontalLimiterVerticalOffset = horizontalLimiterVerticalOffset,
            horizontalLimiterRulerThickness = horizontalLimiterRulerThickness,
            horizontalLimiterRuler = horizontalLimiterRuler,
            horizontalLimiterDimming = horizontalLimiterDimming,
            horizontalLimiterDimmingColor = backgroundColor,
            horizontalLimiterRulerColor = fontColor
        )

        if (isLoading) {
            ReaderLoadingPlaceholder()
        }

        // The recap grows in place from the top of the page, then gets out of
        // the way faster than it came.
        val topInset = maxOf(
            it.calculateTopPadding(),
            androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        )
        androidx.compose.foundation.layout.Box(
            Modifier
                .fillMaxWidth()
                .padding(top = topInset + 8.dp, start = 12.dp, end = 12.dp)
        ) {
            // Keep the last recap while the card leaves, so it has content to fade.
            var shownRecap by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableStateOf(autoRecap)
            }
            if (autoRecap != null) shownRecap = autoRecap
            AnimatedVisibility(
                visible = autoRecap != null && !isLoading,
                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) +
                    androidx.compose.animation.scaleIn(
                        androidx.compose.animation.core.tween(260, easing = androidx.compose.animation.core.CubicBezierEasing(0.16f, 1f, 0.3f, 1f)),
                        initialScale = 0.92f,
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                    ),
                exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) +
                    androidx.compose.animation.scaleOut(
                        androidx.compose.animation.core.tween(140),
                        targetScale = 0.96f,
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                    )
            ) {
                shownRecap?.let { shown ->
                    com.skald.ui.plugins.RecapCard(
                        chapterTitle = shown.recap?.chapterTitle ?: currentChapter?.title,
                        daysAway = shown.daysAway,
                        loading = shown.loading,
                        summary = shown.recap?.text.orEmpty(),
                        lastLines = shown.recap?.leftOff.orEmpty(),
                        onDismiss = { dismissRecap(ReaderEvent.OnDismissRecap) },
                        onCharacters = characters?.let { { showCharacters = true } }
                    )
                }
            }
        }
        }
    }
}

/**
 * What tapping the companion offers while reading.
 *
 * The reader hides its toolbar behind a tap on the page, but the text sits in
 * a SelectionContainer that swallows taps — so reaching chapters, narration or
 * settings meant hunting for a blank patch of margin. The bot is always on
 * screen and always hittable, which makes it the reliable door to all four.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderOptionsSheet(
    narrating: Boolean,
    onDismiss: () -> Unit,
    onListen: () -> Unit,
    onChapters: () -> Unit,
    onRecap: () -> Unit,
    onCharacters: (() -> Unit)?,
    onSettings: () -> Unit,
    onToggleToolbar: () -> Unit
) {

    ModalBottomSheet(onDismissRequest = onDismiss, sheetGesturesEnabled = true) {
        // Listen is omitted while narration already runs: the mini player is
        // on screen then, and a second "start" would restart the book.
        if (!narrating) {
            ReaderOptionRow(
                icon = Icons.Outlined.RecordVoiceOver,
                label = stringResource(R.string.tts_listen),
                onClick = { onListen(); onDismiss() }
            )
        }
        ReaderOptionRow(
            icon = Icons.AutoMirrored.Outlined.MenuBook,
            label = stringResource(R.string.chapters),
            onClick = { onChapters(); onDismiss() }
        )
        // Widget rows appear only while their widget is installed and on.
        if (onCharacters != null) {
            ReaderOptionRow(
                icon = Icons.Outlined.Groups,
                label = stringResource(R.string.reader_option_characters),
                onClick = { onCharacters(); onDismiss() }
            )
        }
        ReaderOptionRow(
            icon = Icons.Outlined.History,
            label = stringResource(R.string.recap_title),
            onClick = { onRecap(); onDismiss() }
        )
        ReaderOptionRow(
            icon = Icons.Outlined.Tune,
            label = stringResource(R.string.reader_settings),
            onClick = { onSettings(); onDismiss() }
        )
        ReaderOptionRow(
            icon = Icons.Outlined.Visibility,
            label = stringResource(R.string.reader_toggle_toolbar),
            onClick = { onToggleToolbar(); onDismiss() }
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ReaderOptionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(16.dp))
        StyledText(text = label, style = MaterialTheme.typography.bodyLarge)
    }
}
