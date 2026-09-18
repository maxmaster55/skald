/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.audiobook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.audiobook.AudiobookVoiceOption
import com.skald.domain.tts.TtsEngineId
import com.skald.ui.common.components.common.SearchTextField
import com.skald.ui.common.components.common.StyledText

/**
 * The audiobook conversion voice/engine picker.
 *
 * Shown after "Generate audiobook" so the user chooses which installed voice
 * renders this book, rather than silently reusing whatever the reader's live
 * narration voice happens to be. Every row carries a conversion-time estimate
 * for this specific book (see [AudiobookVoiceOption]) so the trade-off between
 * a nicer voice and a faster convert is visible up front, and the quickest
 * option is flagged with a "Fastest" chip and sorted to the top.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudiobookVoicePickerSheet(
    options: List<AudiobookVoiceOption>,
    chapterTitles: List<String>,
    loading: Boolean,
    initialBufferChapters: Int,
    onSelect: (engineId: TtsEngineId, startChapterIndex: Int, endChapterIndex: Int, bufferChapters: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var startChapter by remember(chapterTitles) { mutableIntStateOf(0) }
    var endChapter by remember(chapterTitles) { mutableIntStateOf(-1) }
    var bufferChapters by remember { mutableIntStateOf(initialBufferChapters) }
    var pickingStartChapter by remember { mutableStateOf(false) }
    var pickingEndChapter by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Column(Modifier.padding(horizontal = 24.dp)) {
                StyledText(
                    text = stringResource(R.string.audiobook_pick_voice_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.height(4.dp))
                StyledText(
                    text = stringResource(R.string.audiobook_pick_voice_subtitle),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }

            if (chapterTitles.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                StartChapterRow(
                    title = chapterTitles.getOrNull(startChapter),
                    index = startChapter,
                    onClick = { pickingStartChapter = true }
                )
                EndChapterRow(
                    title = chapterTitles.getOrNull(endChapter),
                    index = endChapter,
                    onClick = { pickingEndChapter = true }
                )
                BufferChaptersRow(
                    count = bufferChapters,
                    onChange = { bufferChapters = it }
                )
            }
            Spacer(Modifier.height(12.dp))

            if (loading) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else if (options.isEmpty()) {
                StyledText(
                    text = stringResource(R.string.audiobook_pick_voice_empty),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            } else {
                LazyColumn {
                    items(options, key = { it.engineId }) { option ->
                        VoiceOptionRow(
                            option = option,
                            onClick = { onSelect(option.engineId, startChapter, endChapter, bufferChapters) }
                        )
                    }
                }
            }
        }
    }

    if (pickingStartChapter) {
        StartChapterPickerSheet(
            titles = chapterTitles,
            selected = startChapter,
            onSelect = {
                startChapter = it
                pickingStartChapter = false
            },
            onDismiss = { pickingStartChapter = false }
        )
    }

    if (pickingEndChapter) {
        EndChapterPickerSheet(
            titles = chapterTitles,
            selected = endChapter,
            minIndex = startChapter,
            onSelect = {
                endChapter = it
                pickingEndChapter = false
            },
            onDismiss = { pickingEndChapter = false }
        )
    }
}

@Composable
private fun StartChapterRow(title: String?, index: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            StyledText(
                text = stringResource(R.string.audiobook_start_chapter),
                style = MaterialTheme.typography.bodyLarge
            )
            StyledText(
                text = title?.let {
                    stringResource(R.string.audiobook_start_chapter_value, index + 1, it)
                } ?: stringResource(R.string.audiobook_start_chapter_first),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 1
            )
        }
        TextButton(onClick = onClick) {
            StyledText(stringResource(R.string.tts_change_voice))
        }
    }
}

@Composable
private fun EndChapterRow(title: String?, index: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            StyledText(
                text = stringResource(R.string.audiobook_end_chapter),
                style = MaterialTheme.typography.bodyLarge
            )
            StyledText(
                text = if (index < 0) {
                    stringResource(R.string.audiobook_end_chapter_last)
                } else {
                    stringResource(R.string.audiobook_end_chapter_value, index + 1, title ?: "")
                },
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 1
            )
        }
        TextButton(onClick = onClick) {
            StyledText(stringResource(R.string.tts_change_voice))
        }
    }
}

@Composable
private fun BufferChaptersRow(count: Int, onChange: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            StyledText(
                text = stringResource(R.string.audiobook_buffer_chapters),
                style = MaterialTheme.typography.bodyLarge
            )
            StyledText(
                text = if (count <= 0) {
                    stringResource(R.string.audiobook_buffer_chapters_unlimited)
                } else {
                    stringResource(R.string.audiobook_buffer_chapters_value, count)
                },
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
        IconButton(onClick = { onChange((count - 1).coerceAtLeast(0)) }, enabled = count > 0) {
            StyledText("−", style = MaterialTheme.typography.titleLarge)
        }
        StyledText(
            text = if (count <= 0) "∞" else "$count",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        IconButton(onClick = { onChange(count + 1) }) {
            StyledText("+", style = MaterialTheme.typography.titleLarge)
        }
    }
}

/** A searchable jump-to-chapter list, the same shape as [com.skald.ui.settings.voice.VoicePickerSheet]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartChapterPickerSheet(
    titles: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    var query by remember { mutableStateOf("") }

    val filtered = remember(titles, query) {
        val indexed = titles.withIndex()
        if (query.isBlank()) indexed.toList()
        else indexed.filter { (i, title) ->
            title.contains(query, ignoreCase = true) || "${i + 1}" == query.trim()
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxHeight(0.9f)) {
            StyledText(
                text = stringResource(R.string.audiobook_start_chapter),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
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
                items(filtered, key = { it.index }) { (index, title) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(index) }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = index == selected, onClick = { onSelect(index) })
                        Spacer(Modifier.width(8.dp))
                        StyledText(
                            text = stringResource(R.string.audiobook_start_chapter_value, index + 1, title),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1
                        )
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EndChapterPickerSheet(
    titles: List<String>,
    selected: Int,
    minIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    var query by remember { mutableStateOf("") }

    val filtered = remember(titles, query) {
        val indexed = titles.withIndex()
        if (query.isBlank()) indexed.toList()
        else indexed.filter { (i, title) ->
            title.contains(query, ignoreCase = true) || "${i + 1}" == query.trim()
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxHeight(0.9f)) {
            StyledText(
                text = stringResource(R.string.audiobook_end_chapter),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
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
                items(filtered, key = { it.index }) { (index, title) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .alpha(if (index >= minIndex) 1f else 0.5f)
                            .clickable(enabled = index >= minIndex) { if (index >= minIndex) onSelect(index) }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = index == selected, onClick = { if (index >= minIndex) onSelect(index) }, enabled = index >= minIndex)
                        Spacer(Modifier.width(8.dp))
                        StyledText(
                            text = stringResource(R.string.audiobook_end_chapter_value, index + 1, title),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1
                        )
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                }
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(-1) }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selected == -1, onClick = { onSelect(-1) })
                        Spacer(Modifier.width(8.dp))
                        StyledText(
                            text = stringResource(R.string.audiobook_end_chapter_last),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceOptionRow(option: AudiobookVoiceOption, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = false, onClick = onClick)
        Spacer(Modifier.width(4.dp))

        EngineGlyph(fastest = option.isFastest)
        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StyledText(
                    text = option.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1
                )
                if (option.isFastest) {
                    Spacer(Modifier.width(8.dp))
                    FastestBadge()
                }
            }
            Spacer(Modifier.height(2.dp))
            StyledText(
                text = option.summary,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 2
            )
        }

        Spacer(Modifier.width(12.dp))
        StyledText(
            text = formatConversionTime(option.conversionMs),
            style = MaterialTheme.typography.labelLarge.copy(
                color = if (option.isFastest) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun EngineGlyph(fastest: Boolean) {
    val icon: ImageVector = Icons.Filled.RecordVoiceOver
    Surface(
        shape = CircleShape,
        color = if (fastest) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = Modifier.size(36.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (fastest) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun FastestBadge() {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primary
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Bolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(12.dp)
            )
            Spacer(Modifier.width(2.dp))
            StyledText(
                text = stringResource(R.string.audiobook_fastest_badge),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    }
}

/** e.g. "~4m 30s" or "~1h 12m" for a long book, "~45s" for a very short one. */
@Composable
private fun formatConversionTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return when {
        hours > 0 -> stringResource(R.string.audiobook_conversion_time_hours, hours, minutes)
        minutes > 0 -> stringResource(R.string.audiobook_conversion_time_minutes, minutes, seconds)
        else -> stringResource(R.string.audiobook_conversion_time_seconds, seconds)
    }
}
