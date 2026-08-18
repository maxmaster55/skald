/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.analysis.service.NovelAnalysisService
import com.skald.domain.model.analysis.AnalysisProgress
import com.skald.domain.model.analysis.AnalysisStatus

/**
 * The in-app half of the progress reporting the service also puts in the shade.
 *
 * Shows the same four facts the notification does — what is being analysed, which
 * stage, how far through that stage, and the overall percentage — because a user
 * who has the app open should not have to pull down the notification shade to see
 * what it is doing.
 */
@Composable
fun AnalysisProgressCard(
    progress: AnalysisProgress?,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit = {},
    onCancel: () -> Unit = {},
    onStart: () -> Unit = {},
    onResume: () -> Unit = onStart
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            when {
                progress == null -> {
                    StyledText(
                        text = stringResource(R.string.analysis_not_started),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    TextButton(onClick = onStart) {
                        StyledText(text = stringResource(R.string.analysis_start))
                    }
                }

                progress.status == AnalysisStatus.FAILED -> {
                    StyledText(
                        text = progress.error ?: stringResource(R.string.error_something_went_wrong),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 3
                    )
                    TextButton(onClick = onRetry) {
                        StyledText(text = stringResource(R.string.analysis_retry))
                    }
                }

                progress.status == AnalysisStatus.CANCELLED -> {
                    // Stopped by the user, not finished. The run resumes from the
                    // stage it was interrupted in, so the offer is to continue,
                    // not to start over.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StyledText(
                            text = stringResource(R.string.analysis_cancelled),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        TextButton(onClick = onResume) {
                            StyledText(text = stringResource(R.string.analysis_resume))
                        }
                    }
                }

                progress.isFinished -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StyledText(
                            text = stringResource(R.string.analysis_complete),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        TextButton(onClick = onStart) {
                            StyledText(text = stringResource(R.string.analysis_reanalyse))
                        }
                    }
                }

                else -> {
                    StyledText(
                        text = stringResource(
                            R.string.analysis_progress_stage,
                            stringResource(NovelAnalysisService.stageLabel(progress))
                        ),
                        style = MaterialTheme.typography.titleSmall
                    )

                    // "Characters: 42/87" — the per-item counter is what tells the
                    // user a long stage is moving rather than stuck.
                    if (progress.totalItems > 0) {
                        Spacer(Modifier.height(2.dp))
                        StyledText(
                            text = "${progress.currentItem ?: ""} " +
                                "${progress.completedItems}/${progress.totalItems}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1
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
                            text = stringResource(
                                R.string.analysis_progress_percent,
                                progress.percent
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(onClick = onCancel) {
                            StyledText(text = stringResource(R.string.analysis_cancel))
                        }
                    }
                }
            }
        }
    }
}
