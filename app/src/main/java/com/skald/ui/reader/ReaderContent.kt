/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import com.skald.core.BottomSheet
import com.skald.core.Drawer
import com.skald.core.ui.UIText
import com.skald.domain.model.library.Book
import com.skald.domain.model.reader.ReaderText
import com.skald.domain.model.reader.ReaderText.Chapter
import com.skald.presentation.reader.ReaderEvent
import com.skald.presentation.reader.model.Checkpoint
import com.skald.presentation.reader.model.ReaderFontThickness
import com.skald.presentation.reader.model.ReaderHorizontalGesture
import com.skald.presentation.reader.model.ReaderReadingMode
import com.skald.presentation.reader.model.ReaderTextAlignment
import com.skald.presentation.settings.SettingsEvent
import com.skald.ui.reader.model.FontWithName
import com.skald.ui.theme.model.HorizontalAlignment

@Composable
fun ReaderContent(
    book: Book,
    text: List<ReaderText>,
    bottomSheet: BottomSheet?,
    drawer: Drawer?,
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
    errorMessage: UIText?,
    checkpoints: List<Checkpoint>,
    showMenu: Boolean,
    lockMenu: Boolean,
    showProgressChip: Boolean,
    progressPill: Boolean,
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
    activeHighlight: com.skald.domain.model.analysis.Highlight?,
    askAi: com.skald.presentation.reader.AskAiState?,
    recap: com.skald.presentation.reader.RecapState?,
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
    askAiQuestion: (ReaderEvent.OnAskAiQuestion) -> Unit,
    dismissAskAi: (ReaderEvent.OnDismissAskAi) -> Unit,
    showRecap: (ReaderEvent.OnShowRecap) -> Unit,
    dismissRecap: (ReaderEvent.OnDismissRecap) -> Unit,
    searchSelection: (ReaderEvent.OnSearchSelection) -> Unit,
    showHighlight: (ReaderEvent.OnShowHighlight) -> Unit,
    dismissHighlight: (ReaderEvent.OnDismissHighlight) -> Unit,
    deleteHighlight: (ReaderEvent.OnDeleteHighlight) -> Unit,
    updateHighlight: (ReaderEvent.OnUpdateHighlight) -> Unit,
    scrollToChapter: (ReaderEvent.OnScrollToChapter) -> Unit,
    showSettingsBottomSheet: (ReaderEvent.OnShowSettingsBottomSheet) -> Unit,
    dismissBottomSheet: (ReaderEvent.OnDismissBottomSheet) -> Unit,
    showChaptersDrawer: (ReaderEvent.OnShowChaptersDrawer) -> Unit,
    dismissDrawer: (ReaderEvent.OnDismissDrawer) -> Unit,
    navigateToBookInfo: (ReaderEvent.OnNavigateToBookInfo) -> Unit,
    navigateBack: (ReaderEvent.OnNavigateBack) -> Unit,
    onProgressIndexChange: suspend (Int) -> Unit
) {
    ReaderBottomSheet(
        bottomSheet = bottomSheet,
        menuVisibility = menuVisibility,
        dismissBottomSheet = dismissBottomSheet
    )

    if (errorMessage != null) {
        ReaderErrorPlaceholder(
            errorMessage = errorMessage,
            leave = leave,
            navigateToBookInfo = navigateToBookInfo,
            navigateBack = navigateBack
        )
    } else {
        ReaderScaffold(
            book = book,
            text = text,
            listState = listState,
            currentChapter = currentChapter,
            nestedScrollConnection = nestedScrollConnection,
            fastColorPresetChange = fastColorPresetChange,
            perceptionExpander = perceptionExpander,
            perceptionExpanderPadding = perceptionExpanderPadding,
            perceptionExpanderThickness = perceptionExpanderThickness,
            horizontalLimiter = horizontalLimiter,
            horizontalLimiterHeight = horizontalLimiterHeight,
            horizontalLimiterVerticalOffset = horizontalLimiterVerticalOffset,
            horizontalLimiterRuler = horizontalLimiterRuler,
            horizontalLimiterRulerThickness = horizontalLimiterRulerThickness,
            horizontalLimiterDimming = horizontalLimiterDimming,
            currentChapterProgress = currentChapterProgress,
            isLoading = isLoading,
            checkpoints = checkpoints,
            showMenu = showMenu,
            lockMenu = lockMenu,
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
            progress = progress,
            progressBar = progressBar,
            progressBarPadding = progressBarPadding,
            showProgressChip = showProgressChip,
            progressBarAlignment = progressBarAlignment,
            progressBarFontSize = progressBarFontSize,
            paragraphHeight = paragraphHeight,
            sidePadding = sidePadding,
            bottomBarPadding = bottomBarPadding,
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
            highlights = highlights,
            switchColorPreset = switchColorPreset,
            menuVisibility = menuVisibility,
            leave = leave,
            restoreCheckpoint = restoreCheckpoint,
            scroll = scroll,
            changeProgress = changeProgress,
            openShareApp = openShareApp,
            openWebBrowser = openWebBrowser,
            openTranslator = openTranslator,
            openDictionary = openDictionary,
            highlightSelection = highlightSelection,
            askAiAboutSelection = askAiAboutSelection,
            showRecap = showRecap,
            autoRecap = recap?.takeIf { it.daysAway != null },
            dismissRecap = dismissRecap,
            searchSelection = searchSelection,
            showHighlight = showHighlight,
            showSettingsBottomSheet = showSettingsBottomSheet,
            showChaptersDrawer = showChaptersDrawer,
            navigateBack = navigateBack,
            progressPill = progressPill,
            navigateToBookInfo = navigateToBookInfo,
            onProgressIndexChange = onProgressIndexChange
        )
    }

    ReaderDrawer(
        drawer = drawer,
        chapters = remember(text) { text.filterIsInstance<Chapter>() },
        currentChapter = currentChapter,
        currentChapterProgress = currentChapterProgress,
        scrollToChapter = scrollToChapter,
        dismissDrawer = dismissDrawer
    )

    ReaderHighlightSheet(
        highlight = activeHighlight,
        dismiss = dismissHighlight,
        delete = deleteHighlight,
        update = updateHighlight,
        askAi = askAiAboutSelection
    )

    ReaderAskAiSheet(
        state = askAi,
        ask = askAiQuestion,
        dismiss = dismissAskAi
    )

    // Recaps the reader opened by itself on a return show as a card over the
    // page (see ReaderScaffold); the sheet is for recaps asked for by hand.
    ReaderRecapSheet(
        state = recap?.takeIf { it.daysAway == null },
        bookTitle = book.title,
        dismiss = dismissRecap
    )

    ReaderBackHandler(
        leave = leave,
        navigateBack = navigateBack
    )
}