/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.presentation.reader.ReaderEvent
import com.skald.presentation.reader.RecapState
import com.skald.ui.common.components.common.StyledText

/**
 * "Previously on…": a short summary of the passages just before the reader's
 * position, the lines they last read, and who they have met so far.
 *
 * Opens by itself when someone comes back to a book after a break, and from
 * the reader's companion at any time. Nothing after the reader's position is
 * ever read, so it cannot spoil what comes next.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderRecapSheet(
    state: RecapState?,
    bookTitle: String,
    dismiss: (ReaderEvent.OnDismissRecap) -> Unit
) {
    state ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val recap = state.recap

    ModalBottomSheet(
        onDismissRequest = { dismiss(ReaderEvent.OnDismissRecap) },
        sheetState = sheetState
    ) {
        Column(
            Modifier
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState())
        ) {
            StyledText(
                text = stringResource(R.string.recap_title),
                style = MaterialTheme.typography.titleLarge
            )
            StyledText(
                text = listOfNotNull(bookTitle.ifBlank { null }, recap?.chapterTitle)
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            state.daysAway?.let { days ->
                Spacer(Modifier.height(4.dp))
                StyledText(
                    text = pluralStringResource(R.plurals.recap_welcome_back, days, days),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.primary
                    )
                )
            }

            Spacer(Modifier.height(16.dp))

            when {
                state.loading -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp))
                    StyledText(text = stringResource(R.string.recap_writing))
                }

                recap == null || (recap.text.isEmpty() && recap.leftOff.isEmpty()) -> StyledText(
                    text = stringResource(R.string.recap_nothing_yet),
                    style = MaterialTheme.typography.bodyMedium
                )

                else -> {
                    if (recap.text.isNotEmpty()) {
                        StyledText(text = recap.text, style = MaterialTheme.typography.bodyLarge)
                    } else {
                        StyledText(
                            text = stringResource(R.string.recap_no_model),
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }

                    if (recap.leftOff.isNotEmpty()) {
                        Spacer(Modifier.height(16.dp))
                        StyledText(
                            text = stringResource(R.string.recap_left_off),
                            style = MaterialTheme.typography.labelLarge.copy(
                                color = MaterialTheme.colorScheme.secondary
                            )
                        )
                        Spacer(Modifier.height(4.dp))
                        StyledText(
                            text = recap.leftOff,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }

                    if (recap.characters.isNotEmpty()) {
                        Spacer(Modifier.height(16.dp))
                        StyledText(
                            text = stringResource(R.string.recap_characters),
                            style = MaterialTheme.typography.labelLarge.copy(
                                color = MaterialTheme.colorScheme.secondary
                            )
                        )
                        Spacer(Modifier.height(4.dp))
                        StyledText(
                            text = recap.characters.joinToString(", "),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            FilledTonalButton(
                onClick = { dismiss(ReaderEvent.OnDismissRecap) },
                modifier = Modifier.fillMaxWidth()
            ) {
                StyledText(text = stringResource(R.string.recap_continue))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
