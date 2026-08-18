/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.model.analysis.Highlight
import com.skald.domain.model.analysis.HighlightStyle
import com.skald.presentation.reader.ReaderEvent
import com.skald.ui.common.components.common.StyledText

/**
 * What opens when a highlight is tapped: the saved text, a note, the colour, and
 * the two things a reader wants to do with a passage they already marked —
 * remove it, or ask about it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderHighlightSheet(
    highlight: Highlight?,
    dismiss: (ReaderEvent.OnDismissHighlight) -> Unit,
    delete: (ReaderEvent.OnDeleteHighlight) -> Unit,
    update: (ReaderEvent.OnUpdateHighlight) -> Unit,
    askAi: (ReaderEvent.OnAskAiAboutSelection) -> Unit
) {
    highlight ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var note by remember(highlight.id) { mutableStateOf(highlight.note.orEmpty()) }

    ModalBottomSheet(
        onDismissRequest = { dismiss(ReaderEvent.OnDismissHighlight) },
        sheetState = sheetState
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            StyledText(
                text = highlight.selectedText,
                style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                maxLines = 8
            )

            Spacer(Modifier.height(16.dp))
            StyledText(
                text = stringResource(R.string.selection_highlight_colour),
                style = MaterialTheme.typography.labelMedium
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HighlightStyle.entries.forEach { style ->
                    Spacer(
                        Modifier
                            .size(if (style == highlight.style) 34.dp else 28.dp)
                            .clip(CircleShape)
                            .background(style.swatch())
                            .clickable {
                                update(
                                    ReaderEvent.OnUpdateHighlight(
                                        highlight.copy(style = style, note = note.ifBlank { null })
                                    )
                                )
                            }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                modifier = Modifier.fillMaxWidth(),
                label = { StyledText(text = stringResource(R.string.highlight_note_hint)) }
            )

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { delete(ReaderEvent.OnDeleteHighlight(highlight.id)) }) {
                    StyledText(text = stringResource(R.string.selection_remove_highlight))
                }
                Row {
                    TextButton(
                        onClick = {
                            askAi(
                                ReaderEvent.OnAskAiAboutSelection(highlight.selectedText)
                            )
                        }
                    ) {
                        StyledText(text = stringResource(R.string.selection_ask_ai))
                    }
                    TextButton(
                        onClick = {
                            update(
                                ReaderEvent.OnUpdateHighlight(
                                    highlight.copy(note = note.ifBlank { null })
                                )
                            )
                        }
                    ) {
                        StyledText(text = stringResource(R.string.done))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun HighlightStyle.swatch(): Color = when (this) {
    HighlightStyle.YELLOW -> Color(0xFFFFEB3B)
    HighlightStyle.GREEN -> Color(0xFF4CAF50)
    HighlightStyle.BLUE -> Color(0xFF2196F3)
    HighlightStyle.PINK -> Color(0xFFE91E63)
    HighlightStyle.UNDERLINE -> Color(0xFF9E9E9E)
}
