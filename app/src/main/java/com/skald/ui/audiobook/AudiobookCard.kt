/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.audiobook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.skald.data.audiobook.AudiobookGenerator
import com.skald.domain.audiobook.AudiobookProgress
import com.skald.domain.audiobook.AudiobookStatus
import com.skald.domain.audiobook.AudiobookMath
import com.skald.presentation.audiobook.AudiobookModel
import com.skald.ui.common.components.common.StyledText

/**
 * The audiobook entry point on the book info screen.
 *
 * Four states, deliberately as distinct as the analysis card's: not generated,
 * generating with live progress, ready with playback controls, and the two
 * stop-states (paused for the user, failed for a reason). The size and duration
 * the user is about to commit to are shown up front, and the finished size is
 * shown once the audio exists — a novel is gigabytes, and a feature that
 * silently eats a few GB is a bug.
 */
@Composable
fun AudiobookCard(bookId: Int, modifier: Modifier = Modifier) {
    val model = hiltViewModel<AudiobookModel>()
    val progress by model.progress.collectAsStateWithLifecycle()
    val loaded by model.loaded.collectAsStateWithLifecycle()
    val voiceOptions by model.voiceOptions.collectAsStateWithLifecycle()
    val pickingVoice by model.pickingVoice.collectAsStateWithLifecycle()
    val measuring by model.measuring.collectAsStateWithLifecycle()
    val playback by model.playback.collectAsStateWithLifecycle()
    val chapterTitles by model.chapterTitles.collectAsStateWithLifecycle()
    val defaultBufferChapters by model.defaultBufferChapters.collectAsStateWithLifecycle()

    LaunchedEffect(bookId) { model.init(bookId) }

    var deleteRequested by remember { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            if (!loaded) {
                return@Column
            }
            val current = progress
            when {
                current == null -> NotGenerated(
                    measuring = measuring,
                    onGenerate = model::measure
                )

                // Chapters render in book order, so once the first one is
                // COMPLETE it's already safe to listen — no need to wait out
                // the rest of the book, which keeps rendering in the
                // background while this plays. The partial book still needs
                // its generation controls (stop / resume / retry) here.
                current.hasPlayableAudio -> Ready(
                    progress = current,
                    playing = playback.isActive && playback.bookId == bookId,
                    playbackChapter = if (playback.bookId == bookId) playback.chapterIndex else -1,
                    chapterCount = playback.chapterCount,
                    onTogglePlayPause = model::playOrToggle,
                    onDelete = { deleteRequested = true },
                    onBufferChange = model::setBufferChapters,
                    onStopGeneration = model::cancel,
                    onResumeGeneration = model::resume,
                    onRetryGeneration = model::retry
                )

                current.isGenerating -> Generating(
                    progress = current,
                    onCancel = model::cancel
                )

                current.status == AudiobookStatus.PAUSED -> Paused(
                    progress = current,
                    onResume = model::resume,
                    onDelete = { deleteRequested = true }
                )

                current.status == AudiobookStatus.FAILED -> Failed(
                    progress = current,
                    onRetry = model::retry,
                    onDelete = { deleteRequested = true }
                )
            }
        }
    }

    if (pickingVoice) {
        AudiobookVoicePickerSheet(
            options = voiceOptions,
            chapterTitles = chapterTitles,
            loading = measuring,
            initialBufferChapters = defaultBufferChapters,
            onSelect = model::selectVoice,
            onDismiss = model::dismissVoicePicker
        )
    }

    val deleteProgress = progress
    if (deleteRequested && deleteProgress != null) {
        DeleteDialog(
            sizeBytes = deleteProgress.writtenBytes
                .takeIf { it > 0 }
                ?: deleteProgress.estimatedBytes,
            onDelete = {
                deleteRequested = false
                model.delete()
            },
            onDismiss = { deleteRequested = false }
        )
    }
}

@Composable
private fun NotGenerated(measuring: Boolean, onGenerate: () -> Unit) {
    StyledText(
        text = if (measuring) stringResource(R.string.audiobook_estimating)
        else stringResource(R.string.audiobook_title),
        style = MaterialTheme.typography.titleSmall
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        StyledText(
            text = stringResource(R.string.audiobook_generate),
            style = MaterialTheme.typography.bodyMedium
        )
        TextButton(onClick = onGenerate, enabled = !measuring) {
            StyledText(
                text = stringResource(R.string.audiobook_generate),
                style = MaterialTheme.typography.labelLarge.copy(
                    color = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}

@Composable
private fun Generating(progress: AudiobookProgress, onCancel: () -> Unit) {
    StyledText(
        text = stringResource(R.string.audiobook_title),
        style = MaterialTheme.typography.titleSmall
    )
    Spacer(Modifier.height(4.dp))
    if (progress.chapterCount > 0) {
        StyledText(
            text = stringResource(
                R.string.audiobook_generating_progress,
                (progress.currentChapter + 1).coerceIn(1, progress.chapterCount),
                progress.chapterCount
            ),
            style = MaterialTheme.typography.bodyMedium
        )
    }
    Spacer(Modifier.height(8.dp))
    LinearProgressIndicator(
        progress = { progress.fraction },
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        StyledText(
            text = stringResource(R.string.audiobook_generating_percent, progress.percent),
            style = MaterialTheme.typography.bodySmall
        )
        TextButton(onClick = onCancel) {
            StyledText(
                text = stringResource(R.string.audiobook_cancel_generation),
                style = MaterialTheme.typography.labelLarge.copy(
                    color = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}

@Composable
private fun Paused(progress: AudiobookProgress, onResume: () -> Unit, onDelete: () -> Unit) {
    StyledText(
        text = stringResource(R.string.audiobook_paused, progress.percent),
        style = MaterialTheme.typography.bodyMedium
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onDelete) {
            StyledText(
                text = stringResource(R.string.audiobook_delete),
                style = MaterialTheme.typography.labelLarge.copy(
                    color = MaterialTheme.colorScheme.primary
                )
            )
        }
        TextButton(onClick = onResume) {
            StyledText(
                text = stringResource(R.string.audiobook_resume),
                style = MaterialTheme.typography.labelLarge.copy(
                    color = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}

@Composable
private fun Failed(progress: AudiobookProgress, onRetry: () -> Unit, onDelete: () -> Unit) {
    StyledText(
        text = stringResource(R.string.audiobook_failed),
        style = MaterialTheme.typography.titleSmall
    )
    Spacer(Modifier.height(4.dp))
    StyledText(
        text = errorMessage(progress.error),
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 3
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onDelete) {
            StyledText(
                text = stringResource(R.string.audiobook_delete),
                style = MaterialTheme.typography.labelLarge.copy(
                    color = MaterialTheme.colorScheme.primary
                )
            )
        }
        TextButton(onClick = onRetry) {
            StyledText(
                text = stringResource(R.string.audiobook_retry),
                style = MaterialTheme.typography.labelLarge.copy(
                    color = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}

@Composable
private fun Ready(
    progress: AudiobookProgress,
    playing: Boolean,
    playbackChapter: Int,
    chapterCount: Int,
    onTogglePlayPause: () -> Unit,
    onDelete: () -> Unit,
    onBufferChange: (Int) -> Unit,
    onStopGeneration: () -> Unit,
    onResumeGeneration: () -> Unit,
    onRetryGeneration: () -> Unit
) {
    val size = AudiobookMath.formatBytes(progress.writtenBytes.takeIf { it > 0 } ?: progress.estimatedBytes)
    StyledText(
        text = if (progress.isFinished) {
            stringResource(R.string.audiobook_ready_summary, progress.chapterCount, size)
        } else {
            stringResource(
                R.string.audiobook_partial_summary,
                progress.completedChapters,
                progress.chapterCount,
                size
            )
        },
        style = MaterialTheme.typography.bodyMedium
    )
    if (progress.canRetry) {
        Spacer(Modifier.height(4.dp))
        StyledText(
            text = errorMessage(progress.error),
            style = MaterialTheme.typography.bodySmall
                .copy(color = MaterialTheme.colorScheme.error),
            maxLines = 3
        )
    }
    Spacer(Modifier.height(4.dp))
    StyledText(
        text = formatDuration(progress.durationMs),
        style = MaterialTheme.typography.bodySmall
    )
    if (progress.isGenerating) {
        Spacer(Modifier.height(4.dp))
        StyledText(
            text = stringResource(
                R.string.audiobook_generating_progress,
                (progress.currentChapter + 1).coerceIn(1, progress.chapterCount),
                progress.chapterCount
            ),
            style = MaterialTheme.typography.bodySmall
                .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
        )
        // Live control: still rendering, so this is the point at which
        // changing "how far ahead" actually means something. Once the book
        // is fully done there is nothing left to pace.
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StyledText(
                text = if (progress.bufferChapters <= 0) {
                    stringResource(R.string.audiobook_buffer_chapters_unlimited)
                } else {
                    stringResource(R.string.audiobook_buffer_chapters_value, progress.bufferChapters)
                },
                style = MaterialTheme.typography.bodySmall
                    .copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = { onBufferChange((progress.bufferChapters - 1).coerceAtLeast(0)) },
                enabled = progress.bufferChapters > 0
            ) {
                StyledText("−", style = MaterialTheme.typography.titleMedium)
            }
            IconButton(onClick = { onBufferChange(progress.bufferChapters + 1) }) {
                StyledText("+", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (playing) {
            StyledText(
                text = stringResource(
                    R.string.audiobook_chapter_progress,
                    (playbackChapter + 1).coerceIn(1, chapterCount),
                    chapterCount
                ),
                style = MaterialTheme.typography.bodySmall
            )
        }
        TextButton(onClick = onDelete) {
            StyledText(
                text = stringResource(R.string.audiobook_delete),
                style = MaterialTheme.typography.labelLarge.copy(
                    color = MaterialTheme.colorScheme.primary
                )
            )
        }
        val generationAction = when (progress.status) {
            AudiobookStatus.GENERATING -> R.string.audiobook_cancel_generation to onStopGeneration
            AudiobookStatus.PAUSED -> R.string.audiobook_resume to onResumeGeneration
            AudiobookStatus.FAILED -> R.string.audiobook_retry to onRetryGeneration
            AudiobookStatus.COMPLETE -> null
        }
        if (generationAction != null) {
            TextButton(onClick = generationAction.second) {
                StyledText(
                    text = stringResource(generationAction.first),
                    style = MaterialTheme.typography.labelLarge.copy(
                        color = MaterialTheme.colorScheme.primary
                    )
                )
            }
        }
        TextButton(onClick = onTogglePlayPause) {
            StyledText(
                text = stringResource(if (playing) R.string.audiobook_pause else R.string.audiobook_play),
                style = MaterialTheme.typography.labelLarge.copy(
                    color = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}

@Composable
private fun DeleteDialog(
    sizeBytes: Long,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDelete) {
                StyledText(stringResource(R.string.audiobook_delete_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                StyledText(stringResource(R.string.cancel))
            }
        },
        title = { StyledText(stringResource(R.string.audiobook_delete_title)) },
        text = {
            StyledText(
                stringResource(
                    R.string.audiobook_delete_body,
                    AudiobookMath.formatBytes(sizeBytes)
                )
            )
        }
    )
}

@Composable
private fun errorMessage(error: String?): String = when (error) {
    AudiobookGenerator.NO_MODEL_ERROR -> stringResource(R.string.audiobook_error_no_model)
    AudiobookGenerator.DISK_FULL_ERROR -> stringResource(R.string.audiobook_error_disk_full)
    AudiobookGenerator.NO_TEXT_ERROR -> stringResource(R.string.audiobook_error_no_text)
    else -> stringResource(R.string.audiobook_error_generic)
}

/** e.g. "7 h 12 min", or "42 min" for a book under an hour. */
@Composable
private fun formatDuration(durationMs: Long): String {
    val totalMinutes = (durationMs / 60_000).toInt()
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) {
        stringResource(R.string.audiobook_duration_hours, hours, minutes)
    } else {
        stringResource(R.string.audiobook_duration_minutes, minutes)
    }
}