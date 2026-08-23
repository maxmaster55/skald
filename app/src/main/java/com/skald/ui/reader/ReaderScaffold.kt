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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.skald.ui.reader.model.FontWithName
import com.skald.ui.theme.model.HorizontalAlignment

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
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
    searchSelection: (ReaderEvent.OnSearchSelection) -> Unit,
    showHighlight: (ReaderEvent.OnShowHighlight) -> Unit,
    showSettingsBottomSheet: (ReaderEvent.OnShowSettingsBottomSheet) -> Unit,
    showChaptersDrawer: (ReaderEvent.OnShowChaptersDrawer) -> Unit,
    navigateToBookInfo: (ReaderEvent.OnNavigateToBookInfo) -> Unit,
    navigateBack: (ReaderEvent.OnNavigateBack) -> Unit
) {
    // What paragraph is being read aloud right now, if any, so the layout can
    // draw a small overlay on it. Collected here — not in the narration bar —
    // so the overlay keeps tracking even when the mini player is hidden.
    val narrationBarModel: com.skald.ui.reader.narration.NarrationBarModel =
        androidx.hilt.navigation.compose.hiltViewModel()
    val narrationState by narrationBarModel.state.collectAsStateWithLifecycle()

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
                    ReaderNarrationBar(book = book, text = text, listState = listState)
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
        }
    }
}
