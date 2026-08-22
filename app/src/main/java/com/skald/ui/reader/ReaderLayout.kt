/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader

import android.os.Build
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.model.reader.ReaderText
import com.skald.presentation.reader.ReaderEvent
import com.skald.presentation.reader.model.ReaderFontThickness
import com.skald.presentation.reader.model.ReaderHorizontalGesture
import com.skald.presentation.reader.model.ReaderReadingMode
import com.skald.presentation.reader.model.ReaderTextAlignment
import com.skald.ui.common.components.common.AnimatedVisibility
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.common.components.common.SelectionContainer
import com.skald.ui.common.components.common.SpacedItem
import com.skald.ui.common.helpers.LocalActivity
import com.skald.ui.common.helpers.noRippleClickable
import com.skald.ui.common.helpers.showToast
import com.skald.ui.reader.model.FontWithName
import com.skald.ui.theme.model.HorizontalAlignment

@Composable
fun ReaderLayout(
    text: List<ReaderText>,
    listState: LazyListState,
    contentPadding: PaddingValues,
    verticalPadding: Dp,
    readingMode: ReaderReadingMode = ReaderReadingMode.CONTINUOUS,
    horizontalGesture: ReaderHorizontalGesture,
    horizontalGestureScroll: Float,
    horizontalGestureSensitivity: Dp,
    horizontalGestureAlphaAnim: Boolean,
    horizontalGesturePullAnim: Boolean,
    horizontalGestureDisableScrolling: Boolean,
    highlightedReading: Boolean,
    highlightedReadingThickness: FontWeight,
    highlightedReadingAlpha: Float = 0.18f,
    /** Index of the reader block currently being narrated, or -1 when idle. */
    currentReadingBlockIndex: Int = -1,
    progress: String,
    progressBar: Boolean,
    progressBarPadding: Dp,
    progressBarAlignment: HorizontalAlignment,
    progressBarFontSize: TextUnit,
    paragraphHeight: Dp,
    sidePadding: Dp,
    progressPill: Boolean,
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
    isLoading: Boolean,
    showMenu: Boolean,
    highlights: List<com.skald.domain.model.analysis.Highlight>,
    menuVisibility: (ReaderEvent.OnMenuVisibility) -> Unit,
    openShareApp: (ReaderEvent.OnOpenShareApp) -> Unit,
    openWebBrowser: (ReaderEvent.OnOpenWebBrowser) -> Unit,
    openTranslator: (ReaderEvent.OnOpenTranslator) -> Unit,
    openDictionary: (ReaderEvent.OnOpenDictionary) -> Unit,
    highlightSelection: (ReaderEvent.OnHighlightSelection) -> Unit,
    askAiAboutSelection: (ReaderEvent.OnAskAiAboutSelection) -> Unit,
    searchSelection: (ReaderEvent.OnSearchSelection) -> Unit,
    showHighlight: (ReaderEvent.OnShowHighlight) -> Unit
) {
    // A highlight can span paragraphs, so it is indexed under every one it
    // touches. Built once per change rather than scanned per paragraph, which
    // matters on a book with hundreds of highlights.
    val highlightsByIndex = androidx.compose.runtime.remember(highlights) {
        buildMap<Int, MutableList<com.skald.domain.model.analysis.Highlight>> {
            highlights.forEach { highlight ->
                for (index in highlight.readerIndex..highlight.endReaderIndex) {
                    getOrPut(index) { mutableListOf() }.add(highlight)
                }
            }
        }
    }
    val activity = LocalActivity.current
    SelectionContainer(
        onCopyRequested = {
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
                activity.getString(R.string.copied)
                    .showToast(context = activity, longToast = false)
            }
        },
        onShareRequested = { textToShare ->
            openShareApp(
                ReaderEvent.OnOpenShareApp(
                    textToShare = textToShare
                )
            )
        },
        onWebSearchRequested = { textToSearch ->
            openWebBrowser(
                ReaderEvent.OnOpenWebBrowser(
                    textToSearch = textToSearch
                )
            )
        },
        onTranslateRequested = { textToTranslate ->
            openTranslator(
                ReaderEvent.OnOpenTranslator(
                    textToTranslate = textToTranslate,
                    translateWholeParagraph = false
                )
            )
        },
        onDictionaryRequested = { textToDefine ->
            openDictionary(
                ReaderEvent.OnOpenDictionary(
                    textToDefine = textToDefine
                )
            )
        },
        onHighlightRequested = { selectedText ->
            highlightSelection(ReaderEvent.OnHighlightSelection(selectedText = selectedText))
        },
        onAskAiRequested = { selectedText ->
            askAiAboutSelection(
                ReaderEvent.OnAskAiAboutSelection(selectedText = selectedText)
            )
        },
        onSearchNovelRequested = { selectedText ->
            searchSelection(ReaderEvent.OnSearchSelection(selectedText = selectedText))
        },
        onSaveQuoteRequested = { selectedText ->
            highlightSelection(
                ReaderEvent.OnHighlightSelection(selectedText = selectedText, asQuote = true)
            )
        }
    ) { toolbarHidden ->
        Column(
            Modifier
                .fillMaxSize()
                .background(backgroundColor)
                .then(
                    if (!isLoading && toolbarHidden) {
                        Modifier.noRippleClickable(
                            onClick = {
                                menuVisibility(
                                    ReaderEvent.OnMenuVisibility(
                                        show = !showMenu,
                                        saveCheckpoint = true
                                    )
                                )
                            }
                        )
                    } else Modifier
                )
                .padding(contentPadding)
                .padding(vertical = verticalPadding)
                .readerHorizontalGesture(
                    listState = listState,
                    horizontalGesture = horizontalGesture,
                    horizontalGestureScroll = horizontalGestureScroll,
                    horizontalGestureSensitivity = horizontalGestureSensitivity,
                    horizontalGestureAlphaAnim = horizontalGestureAlphaAnim,
                    horizontalGesturePullAnim = horizontalGesturePullAnim,
                    isLoading = isLoading
                )
        ) {
            val renderEntry: @Composable androidx.compose.foundation.lazy.LazyItemScope.(Int, ReaderText) -> Unit = { index, entry ->
                ReaderLayoutText(
                    showMenu = showMenu,
                    entry = entry,
                    imagesCornersRoundness = imagesCornersRoundness,
                    imagesAlignment = imagesAlignment,
                    imagesWidth = imagesWidth,
                    imagesColorEffects = imagesColorEffects,
                    fontFamily = fontFamily,
                    fontColor = fontColor,
                    lineHeight = lineHeight,
                    fontThickness = fontThickness,
                    fontStyle = fontStyle,
                    chapterTitleAlignment = chapterTitleAlignment,
                    textAlignment = textAlignment,
                    horizontalAlignment = horizontalAlignment,
                    fontSize = fontSize,
                    letterSpacing = letterSpacing,
                    sidePadding = sidePadding,
                    paragraphIndentation = paragraphIndentation,
                    doubleClickTranslation = doubleClickTranslation,
                    highlightedReading = highlightedReading,
                    highlightedReadingThickness = highlightedReadingThickness,
                    highlightedReadingAlpha = highlightedReadingAlpha,
                    currentReadingBlockIndex = currentReadingBlockIndex,
                    toolbarHidden = toolbarHidden,
                    highlights = highlightsByIndex[index].orEmpty(),
                    readerIndex = index,
                    showHighlight = showHighlight,
                    openTranslator = openTranslator,
                    menuVisibility = menuVisibility
                )
            }

            when (readingMode) {
                ReaderReadingMode.CONTINUOUS -> {
                    LazyColumnWithScrollbar(
                        state = listState,
                        enableScrollbar = false,
                        parentModifier = Modifier.weight(1f),
                        modifier = Modifier,
                        userScrollEnabled = !horizontalGestureDisableScrolling,
                        contentPadding = PaddingValues(
                            top = (WindowInsets.displayCutout.asPaddingValues()
                                .calculateTopPadding() + paragraphHeight)
                                .coerceAtLeast(18.dp),
                            bottom = (WindowInsets.displayCutout.asPaddingValues()
                                .calculateBottomPadding() + paragraphHeight)
                                .coerceAtLeast(18.dp),
                        )
                    ) {
                        itemsIndexed(
                            text,
                            key = { index, _ -> index }
                        ) { index, entry ->
                            val previousEntry = text.getOrNull(index - 1)

                            when {
                                !images && (entry is ReaderText.Image || previousEntry is ReaderText.Image) -> return@itemsIndexed
                                !imagesCaptions && previousEntry is ReaderText.Image -> return@itemsIndexed
                                else -> {
                                    SpacedItem(
                                        index = index,
                                        spacing = paragraphHeight
                                    ) {
                                        renderEntry(index, entry)
                                    }
                                }
                            }
                        }
                    }
                }

                ReaderReadingMode.PAGINATED -> {
                    // Genuine pagination is a text-measurement problem (fitting
                    // paragraphs exactly to the viewport). As a pragmatic,
                    // well-scoped approximation, each *chapter* becomes a page:
                    // content is split into discrete, full-screen pages and
                    // swiping left/right animates a page-turn (slide)
                    // transition between them via HorizontalPager. A chapter
                    // longer than one screen still scrolls vertically inside
                    // its own page.
                    //
                    // Only chapter START indices are stored: ranges are derived
                    // per page without materializing anything, so a streaming
                    // emission that appends chapters never re-allocates the
                    // existing pages.
                    val pageStarts = remember(text) {
                        val starts = mutableListOf<Int>()
                        text.forEachIndexed { index, entry ->
                            if (entry is ReaderText.Chapter && index != 0 && starts.lastOrNull() != index) {
                                starts += index
                            }
                        }
                        starts.toIntArray()
                    }
                    val pageCount = pageStarts.size + 1
                    val pagerState = rememberPagerState(pageCount = { pageCount })

                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.weight(1f),
                        userScrollEnabled = !horizontalGestureDisableScrolling
                    ) { page ->
                        val rangeStart = pageStarts.getOrNull(page - 1)?.plus(1) ?: 0
                        val rangeEndInclusive = pageStarts.getOrNull(page)
                            ?.minus(1)
                            ?: text.lastIndex
                        val pageSize = (rangeEndInclusive - rangeStart + 1).coerceAtLeast(0)
                        val pageListState = androidx.compose.foundation.lazy.rememberLazyListState()

                        LazyColumnWithScrollbar(
                            state = pageListState,
                            enableScrollbar = false,
                            parentModifier = Modifier.fillMaxSize(),
                            modifier = Modifier,
                            userScrollEnabled = true,
                            contentPadding = PaddingValues(
                                top = (WindowInsets.displayCutout.asPaddingValues()
                                    .calculateTopPadding() + paragraphHeight)
                                    .coerceAtLeast(18.dp),
                                bottom = (WindowInsets.displayCutout.asPaddingValues()
                                    .calculateBottomPadding() + paragraphHeight)
                                    .coerceAtLeast(18.dp),
                            )
                        ) {
                            items(
                                count = pageSize,
                                key = { rangeStart + it }
                            ) { offset ->
                                val index = rangeStart + offset
                                val entry = text[index]
                                val previousEntry = text.getOrNull(index - 1)

                                when {
                                    !images && (entry is ReaderText.Image || previousEntry is ReaderText.Image) -> return@items
                                    !imagesCaptions && previousEntry is ReaderText.Image -> return@items
                                    else -> {
                                        SpacedItem(
                                            index = index,
                                            spacing = paragraphHeight
                                        ) {
                                            renderEntry(index, entry)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = !showMenu && progressBar,
                enter = slideInVertically { it } + expandVertically(),
                exit = slideOutVertically { it } + shrinkVertically()
            ) {
                ReaderProgressBar(
                    progress = progress,
                    progressBarPadding = progressBarPadding,
                    progressBarAlignment = progressBarAlignment,
                    progressBarFontSize = progressBarFontSize,
                    pillStyle = progressPill,
                    fontColor = fontColor,
                    sidePadding = sidePadding
                )
            }
        }
    }
}