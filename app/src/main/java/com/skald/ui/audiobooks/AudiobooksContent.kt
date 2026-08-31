/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.audiobooks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.domain.audiobook.AudiobookPlaybackState
import com.skald.domain.audiobook.AudiobookPlaybackStatus
import com.skald.domain.audiobook.AudiobookStatus
import com.skald.presentation.audiobooks.AudiobookShelfItem
import com.skald.presentation.audiobooks.AudiobooksState
import com.skald.ui.common.components.common.AsyncCoverImage
import com.skald.ui.common.components.common.StyledText

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AudiobooksContent(
    state: AudiobooksState,
    onOpenBook: (Int) -> Unit,
    onOpenLibrary: () -> Unit,
    onBrowse: () -> Unit,
    onOpenSettings: () -> Unit,
    onPlayOrToggle: (Int) -> Unit,
    onResumeGeneration: (Int) -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit
) {
    Scaffold(
        topBar = {
            LargeTopAppBar(
                title = { StyledText(stringResource(R.string.audiobooks_screen)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.settings_screen)
                        )
                    }
                }
            )
        }
    ) { padding ->
        when {
            !state.loaded -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                LoadingIndicator(
                    modifier = Modifier.size(48.dp),
                    color = MaterialTheme.colorScheme.primary
                )
            }

            state.items.isEmpty() -> AudiobooksEmpty(
                onOpenLibrary = onOpenLibrary,
                onBrowse = onBrowse,
                modifier = Modifier.fillMaxSize().padding(padding)
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = 104.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.playback.isActive) {
                    item(key = "now_playing") {
                        NowPlayingCard(
                            playback = state.playback,
                            onPlayOrToggle = { onPlayOrToggle(state.playback.bookId) },
                            onPreviousChapter = onPreviousChapter,
                            onNextChapter = onNextChapter
                        )
                    }
                }
                item(key = "your_audiobooks") {
                    StyledText(
                        text = stringResource(R.string.audiobook_shelf_yours),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                    )
                }
                items(state.items, key = AudiobookShelfItem::bookId) { item ->
                    AudiobookShelfCard(
                        item = item,
                        playback = state.playback,
                        onOpen = { onOpenBook(item.bookId) },
                        onPlayOrToggle = { onPlayOrToggle(item.bookId) },
                        onResumeGeneration = { onResumeGeneration(item.bookId) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AudiobooksEmpty(
    onOpenLibrary: () -> Unit,
    onBrowse: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.size(112.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Icon(
                imageVector = Icons.Outlined.Headphones,
                contentDescription = null,
                modifier = Modifier.padding(28.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Spacer(Modifier.height(24.dp))
        StyledText(
            text = stringResource(R.string.audiobook_shelf_empty_title),
            style = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        StyledText(
            text = stringResource(R.string.audiobook_shelf_empty_body),
            style = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onOpenLibrary, modifier = Modifier.fillMaxWidth()) {
            StyledText(stringResource(R.string.audiobook_shelf_open_library))
        }
        TextButton(onClick = onBrowse, modifier = Modifier.fillMaxWidth()) {
            StyledText(stringResource(R.string.audiobook_shelf_browse))
        }
    }
}

@Composable
private fun NowPlayingCard(
    playback: AudiobookPlaybackState,
    onPlayOrToggle: () -> Unit,
    onPreviousChapter: () -> Unit,
    onNextChapter: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Column(Modifier.padding(18.dp)) {
            StyledText(
                text = stringResource(R.string.audiobook_shelf_now_playing),
                style = MaterialTheme.typography.labelLarge.copy(
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(
                    uri = playback.coverUri,
                    title = playback.bookTitle,
                    modifier = Modifier.size(width = 56.dp, height = 80.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = playback.bookTitle,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2
                    )
                    StyledText(
                        text = playback.chapterTitle.ifBlank {
                            stringResource(
                                R.string.audiobook_chapter_progress,
                                playback.chapterIndex + 1,
                                playback.chapterCount
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            LinearProgressIndicator(
                progress = { playback.chapterFraction },
                modifier = Modifier.fillMaxWidth().height(5.dp),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.18f)
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPreviousChapter) {
                    Icon(Icons.Default.SkipPrevious, stringResource(R.string.tts_previous))
                }
                Spacer(Modifier.width(18.dp))
                FilledIconButton(onClick = onPlayOrToggle, modifier = Modifier.size(56.dp)) {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = stringResource(
                            if (playback.isPlaying) R.string.audiobook_pause else R.string.audiobook_play
                        )
                    )
                }
                Spacer(Modifier.width(18.dp))
                IconButton(onClick = onNextChapter) {
                    Icon(Icons.Default.SkipNext, stringResource(R.string.tts_next))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AudiobookShelfCard(
    item: AudiobookShelfItem,
    playback: AudiobookPlaybackState,
    onOpen: () -> Unit,
    onPlayOrToggle: () -> Unit,
    onResumeGeneration: () -> Unit
) {
    val isCurrent = playback.isActive && playback.bookId == item.bookId
    val isPlaying = isCurrent && playback.isPlaying
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(Modifier.padding(14.dp)) {
            Cover(
                uri = item.coverUri,
                title = item.title,
                modifier = Modifier.size(width = 76.dp, height = 112.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                StyledText(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                if (item.author.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    StyledText(
                        item.author,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        maxLines = 1
                    )
                }
                Spacer(Modifier.height(8.dp))
                StyledText(
                    text = statusLabel(item),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = if (item.status == AudiobookStatus.FAILED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )
                )
                if (item.status == AudiobookStatus.GENERATING) {
                    Spacer(Modifier.height(7.dp))
                    LinearWavyProgressIndicator(
                        progress = { item.fraction },
                        modifier = Modifier.fillMaxWidth().height(5.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (item.status) {
                        AudiobookStatus.COMPLETE -> Button(onClick = onPlayOrToggle) {
                            StyledText(
                                stringResource(if (isPlaying) R.string.audiobook_pause else R.string.audiobook_play)
                            )
                        }
                        AudiobookStatus.GENERATING -> if (item.hasPlayableAudio) {
                            Button(onClick = onPlayOrToggle) {
                                StyledText(
                                    stringResource(if (isPlaying) R.string.audiobook_pause else R.string.audiobook_play)
                                )
                            }
                        }
                        AudiobookStatus.PAUSED -> {
                            Button(onClick = onResumeGeneration) {
                                StyledText(stringResource(R.string.audiobook_resume))
                            }
                            if (item.hasPlayableAudio) {
                                TextButton(onClick = onPlayOrToggle) {
                                    StyledText(
                                        stringResource(
                                            if (isPlaying) R.string.audiobook_pause else R.string.audiobook_play
                                        )
                                    )
                                }
                            }
                        }
                        AudiobookStatus.FAILED -> {
                            Button(onClick = onResumeGeneration) {
                                StyledText(stringResource(R.string.audiobook_retry))
                            }
                            if (item.hasPlayableAudio) {
                                TextButton(onClick = onPlayOrToggle) {
                                    StyledText(stringResource(R.string.audiobook_play))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun statusLabel(item: AudiobookShelfItem): String = when (item.status) {
    AudiobookStatus.GENERATING -> stringResource(R.string.audiobook_shelf_generating, item.percent)
    AudiobookStatus.PAUSED -> stringResource(
        R.string.audiobook_shelf_chapters_ready,
        item.completedChapters,
        item.chapterCount
    )
    AudiobookStatus.COMPLETE -> stringResource(
        R.string.audiobook_ready_summary,
        item.chapterCount,
        item.durationMs.asDuration()
    )
    AudiobookStatus.FAILED -> item.error?.takeIf(String::isNotBlank)
        ?: stringResource(R.string.audiobook_failed)
}

@Composable
private fun Cover(uri: android.net.Uri?, title: String, modifier: Modifier) {
    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    ) {
        if (uri != null) {
            AsyncCoverImage(uri = uri, contentDescription = title, modifier = Modifier.fillMaxSize())
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                contentDescription = null,
                modifier = Modifier.fillMaxWidth(0.5f).aspectRatio(1f).align(Alignment.Center),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Long.asDuration(): String {
    val minutes = (this / 60_000L).coerceAtLeast(0)
    val hours = minutes / 60
    return if (hours > 0) {
        stringResource(R.string.audiobook_duration_hours, hours, minutes % 60)
    } else {
        stringResource(R.string.audiobook_duration_minutes, minutes)
    }
}
