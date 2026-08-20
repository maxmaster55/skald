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
import com.skald.domain.audiobook.AudiobookEstimate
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
    val estimate by model.estimate.collectAsStateWithLifecycle()
    val measuring by model.measuring.collectAsStateWithLifecycle()
    val playback by model.playback.collectAsStateWithLifecycle()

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

                current.isFinished -> Ready(
                    progress = current,
                    playing = playback.isActive && playback.bookId == bookId,
                    playbackChapter = if (playback.bookId == bookId) playback.chapterIndex else -1,
                    chapterCount = playback.chapterCount,
                    onTogglePlayPause = model::togglePlayPause,
                    onDelete = { deleteRequested = true }
                )
            }
        }
    }

    val currentEstimate = estimate
    if (currentEstimate != null) {
        EstimateDialog(
            estimate = currentEstimate,
            onConfirm = model::confirmGenerate,
            onDismiss = model::dismissEstimate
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
    onDelete: () -> Unit
) {
    val size = AudiobookMath.formatBytes(progress.writtenBytes.takeIf { it > 0 } ?: progress.estimatedBytes)
    StyledText(
        text = stringResource(R.string.audiobook_ready_summary, progress.chapterCount, size),
        style = MaterialTheme.typography.bodyMedium
    )
    Spacer(Modifier.height(4.dp))
    StyledText(
        text = formatDuration(progress.durationMs),
        style = MaterialTheme.typography.bodySmall
    )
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
private fun EstimateDialog(
    estimate: AudiobookEstimate,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onConfirm) {
                StyledText(stringResource(R.string.audiobook_estimate_start))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                StyledText(stringResource(R.string.cancel))
            }
        },
        title = { StyledText(stringResource(R.string.audiobook_estimate_title)) },
        text = {
            StyledText(
                stringResource(
                    R.string.audiobook_estimate_body,
                    AudiobookMath.formatBytes(estimate.bytes),
                    formatDuration(estimate.durationMs)
                )
            )
        }
    )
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