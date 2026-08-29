/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.voice

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.tts.TtsVoice
import com.skald.ui.common.components.common.SearchTextField
import com.skald.ui.common.components.common.StyledText

/**
 * The voice picker.
 *
 * Voices used to be rendered as radio rows inline in the settings list, which is
 * fine for the system engine's handful and unusable for Piper's 904 — the rest
 * of the screen sat below a thousand-row wall. Moving them into a sheet with a
 * filter makes the count irrelevant: the settings screen shows the one voice in
 * use, and finding another is typing three letters of its name or language.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoicePickerSheet(
    voices: List<TtsVoice>,
    selectedVoiceId: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    previewingVoiceId: Int? = null,
    onPreview: (Int) -> Unit = {},
    onStopPreview: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    var query by remember { mutableStateOf("") }

    val filtered = remember(voices, query) {
        if (query.isBlank()) voices
        else voices.filter { voice ->
            voice.displayName.contains(query, ignoreCase = true) ||
                voice.language.contains(query, ignoreCase = true)
        }
    }

    // Open on the voice in use rather than at the top; scrolling to speaker 471
    // by hand is not a reasonable way to see what is currently selected.
    LaunchedEffect(filtered, selectedVoiceId) {
        if (query.isNotBlank()) return@LaunchedEffect
        val position = filtered.indexOfFirst { it.id == selectedVoiceId }
        if (position > 0) listState.scrollToItem(position)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxHeight(0.9f)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StyledText(
                    text = stringResource(R.string.tts_voice),
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.width(12.dp))
                StyledText(
                    text = "${voices.size}",
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }

            Spacer(Modifier.height(8.dp))
            SearchTextField(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                initialQuery = "",
                onQueryChange = { query = it },
                onSearch = {}
            )
            Spacer(Modifier.height(8.dp))

            LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
                items(filtered, key = { it.id }) { voice ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelect(voice.id)
                                onDismiss()
                            }
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Start
                    ) {
                        RadioButton(
                            selected = voice.id == selectedVoiceId,
                            onClick = {
                                onSelect(voice.id)
                                onDismiss()
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            StyledText(
                                text = voice.displayName,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1
                            )
                            StyledText(
                                text = voice.language,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                maxLines = 1
                            )
                        }

                        val isPlayingThis = previewingVoiceId == voice.id
                        IconButton(
                            onClick = {
                                if (isPlayingThis) onStopPreview() else onPreview(voice.id)
                            }
                        ) {
                            if (isPlayingThis) {
                                Icon(
                                    imageVector = Icons.Filled.Stop,
                                    contentDescription = stringResource(R.string.tts_voice_preview_stop)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = stringResource(R.string.tts_voice_preview)
                                )
                            }
                        }
                    }
                }

                if (filtered.isEmpty()) {
                    item {
                        StyledText(
                            text = stringResource(R.string.tts_no_voices_match, query),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    }
}
