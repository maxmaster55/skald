/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.presentation.reader.AskAiState
import com.skald.presentation.reader.ReaderEvent
import com.skald.ui.common.components.common.StyledText

/**
 * "Ask AI" on a selected passage.
 *
 * The passage is shown above the question so it is obvious what the answer is
 * about, and the answer comes from retrieval over this novel rather than the
 * model's own recollection — the same grounded path the search screen uses.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderAskAiSheet(
    state: AskAiState?,
    ask: (ReaderEvent.OnAskAiQuestion) -> Unit,
    dismiss: (ReaderEvent.OnDismissAskAi) -> Unit
) {
    state ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var question by remember(state.passage) { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = { dismiss(ReaderEvent.OnDismissAskAi) },
        sheetState = sheetState
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            StyledText(
                text = stringResource(R.string.ask_ai_title),
                style = MaterialTheme.typography.titleMedium
            )

            Spacer(Modifier.height(8.dp))
            StyledText(
                text = state.passage,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 5
            )

            if (!state.available) {
                Spacer(Modifier.height(12.dp))
                StyledText(
                    text = stringResource(R.string.ask_ai_unavailable),
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { StyledText(text = stringResource(R.string.ask_ai_hint)) }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        enabled = question.isNotBlank() && !state.loading,
                        onClick = { ask(ReaderEvent.OnAskAiQuestion(question)) }
                    ) {
                        StyledText(text = stringResource(R.string.selection_ask_ai))
                    }
                }

                if (state.loading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(Modifier.size(16.dp))
                        StyledText(text = stringResource(R.string.novel_search_thinking))
                    }
                }

                state.answer?.let { answer ->
                    Spacer(Modifier.height(12.dp))
                    StyledText(
                        text = answer,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}
