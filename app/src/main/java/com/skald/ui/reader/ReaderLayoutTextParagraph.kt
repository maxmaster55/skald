/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import com.skald.domain.model.analysis.Highlight
import com.skald.domain.model.reader.ReaderText.Text
import com.skald.presentation.reader.ReaderEvent
import com.skald.presentation.reader.model.ReaderFontThickness
import com.skald.presentation.reader.model.ReaderTextAlignment
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.helpers.noRippleClickable
import com.skald.ui.reader.model.FontWithName

@Composable
fun LazyItemScope.ReaderLayoutTextParagraph(
    paragraph: Text,
    showMenu: Boolean,
    fontFamily: FontWithName,
    fontColor: Color,
    lineHeight: TextUnit,
    fontThickness: ReaderFontThickness,
    fontStyle: FontStyle,
    textAlignment: ReaderTextAlignment,
    horizontalAlignment: Alignment.Horizontal,
    fontSize: TextUnit,
    letterSpacing: TextUnit,
    sidePadding: Dp,
    paragraphIndentation: TextUnit,
    doubleClickTranslation: Boolean,
    highlightedReading: Boolean,
    highlightedReadingThickness: FontWeight,
    toolbarHidden: Boolean,
    /** Saved highlights that touch this paragraph. Usually empty. */
    highlights: List<Highlight> = emptyList(),
    readerIndex: Int = -1,
    showHighlight: (ReaderEvent.OnShowHighlight) -> Unit = {},
    openTranslator: (ReaderEvent.OnOpenTranslator) -> Unit,
    menuVisibility: (ReaderEvent.OnMenuVisibility) -> Unit
) {
    // Highlights are painted as span styles over the paragraph's own annotated
    // string rather than drawn behind it. That keeps them exactly on the glyphs
    // at any font size or line height, and costs nothing when there are none.
    val line = remember(paragraph.line, highlights, readerIndex) {
        if (highlights.isEmpty()) paragraph.line
        else buildAnnotatedString {
            append(paragraph.line)
            highlights.forEach { highlight ->
                val range = highlight.rangeIn(readerIndex, paragraph.line.text.length)
                    ?: return@forEach
                addStyle(
                    style = highlight.style.spanStyle(),
                    start = range.first,
                    end = range.last + 1
                )
            }
        }
    }

    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Column(
        modifier = Modifier
            .animateItem(fadeInSpec = null, fadeOutSpec = null)
            .fillMaxWidth()
            .padding(horizontal = sidePadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = horizontalAlignment
    ) {
        StyledText(
            text = line,
            onTextLayout = { layout = it },
            modifier = Modifier.then(
                // Only attached when there is something to tap. A paragraph with
                // no highlights keeps exactly the gesture handling it had before.
                if (highlights.isNotEmpty() && toolbarHidden) {
                    Modifier.pointerInput(highlights, layout) {
                        detectTapGestures { position ->
                            val offset = layout?.getOffsetForPosition(position)
                            val tapped = offset?.let { at ->
                                highlights.firstOrNull { highlight ->
                                    highlight.rangeIn(readerIndex, paragraph.line.text.length)
                                        ?.contains(at) == true
                                }
                            }
                            if (tapped != null) {
                                showHighlight(ReaderEvent.OnShowHighlight(tapped))
                            } else {
                                menuVisibility(
                                    ReaderEvent.OnMenuVisibility(
                                        show = !showMenu,
                                        saveCheckpoint = true
                                    )
                                )
                            }
                        }
                    }
                } else Modifier
            ).then(
                if (doubleClickTranslation && toolbarHidden) {
                    Modifier.noRippleClickable(
                        onDoubleClick = {
                            openTranslator(
                                ReaderEvent.OnOpenTranslator(
                                    textToTranslate = paragraph.line.text,
                                    translateWholeParagraph = true
                                )
                            )
                        },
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
            ),
            style = TextStyle(
                fontFamily = fontFamily.font,
                fontWeight = fontThickness.thickness,
                textAlign = textAlignment.textAlignment,
                textIndent = TextIndent(firstLine = paragraphIndentation),
                fontStyle = fontStyle,
                letterSpacing = letterSpacing,
                fontSize = fontSize,
                lineHeight = lineHeight,
                color = fontColor,
                lineBreak = LineBreak.Paragraph
            ),
            highlightText = highlightedReading,
            highlightThickness = highlightedReadingThickness
        )
    }
}
/**
 * How each highlight style paints. Colours are semi-transparent so the text
 * underneath stays readable on both light and dark reader backgrounds, and
 * UNDERLINE exists for readers who find a block of colour distracting.
 */
private fun com.skald.domain.model.analysis.HighlightStyle.spanStyle(): SpanStyle = when (this) {
    com.skald.domain.model.analysis.HighlightStyle.YELLOW ->
        SpanStyle(background = Color(0x66FFEB3B))

    com.skald.domain.model.analysis.HighlightStyle.GREEN ->
        SpanStyle(background = Color(0x664CAF50))

    com.skald.domain.model.analysis.HighlightStyle.BLUE ->
        SpanStyle(background = Color(0x662196F3))

    com.skald.domain.model.analysis.HighlightStyle.PINK ->
        SpanStyle(background = Color(0x66E91E63))

    com.skald.domain.model.analysis.HighlightStyle.UNDERLINE ->
        SpanStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
}
