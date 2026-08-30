/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.tts.TtsPreferences
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.components.settings.SegmentedButtonWithTitle
import com.skald.ui.common.model.ListItem
import com.skald.ui.settings.components.SettingsSectionHeader

/**
 * The technical/compute settings pulled off the AI and Voice tabs: model
 * priority, the GPU/NPU switches, and the hardware benchmark. Everyday
 * narration controls (voice, speed, downloads) stay on their own tabs —
 * this one is for the "why is it slow" / "which backend is it using"
 * questions, not something most people ever need to open.
 */
@Composable
fun AdvancedSettingsLayout(
    listState: LazyListState,
    paddingValues: PaddingValues,
    modelPriority: String,
    onModelPriorityChange: (String) -> Unit,
    gpuEnabled: Boolean,
    gpuUsableAnywhere: Boolean,
    gpuSubtitle: String,
    onGpuChange: (Boolean) -> Unit,
    ttsProvider: String,
    onTtsProviderChange: (String) -> Unit,
    benchmarking: Boolean,
    onRunBenchmark: () -> Unit,
    onOpenRanking: () -> Unit,
    defaultBufferChapters: Int,
    onDefaultBufferChaptersChange: (Int) -> Unit
) {
    LazyColumnWithScrollbar(
        Modifier
            .fillMaxSize()
            .padding(top = paddingValues.calculateTopPadding()),
        state = listState,
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        item(key = "model-priority") {
            Column(Modifier.fillMaxWidth()) {
                SegmentedButtonWithTitle(
                    title = stringResource(R.string.ai_model_priority),
                    buttons = listOf(
                        ListItem(
                            item = TtsPreferences.PRIORITY_MANUAL,
                            title = stringResource(R.string.ai_priority_manual),
                            selected = modelPriority == TtsPreferences.PRIORITY_MANUAL
                        ),
                        ListItem(
                            item = TtsPreferences.PRIORITY_SPEED,
                            title = stringResource(R.string.ai_priority_speed),
                            selected = modelPriority == TtsPreferences.PRIORITY_SPEED
                        ),
                        ListItem(
                            item = TtsPreferences.PRIORITY_QUALITY,
                            title = stringResource(R.string.ai_priority_quality),
                            selected = modelPriority == TtsPreferences.PRIORITY_QUALITY
                        )
                    ),
                    onClick = onModelPriorityChange
                )
                StyledText(
                    text = stringResource(R.string.ai_model_priority_desc),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                )
            }
        }

        item(key = "compute") {
            SettingsSectionHeader(stringResource(R.string.model_backend))
            AdvancedSettingRow(
                title = stringResource(R.string.ai_gpu),
                subtitle = gpuSubtitle,
                checked = gpuEnabled,
                enabled = gpuUsableAnywhere,
                onChange = onGpuChange
            )
            Column(Modifier.fillMaxWidth()) {
                SegmentedButtonWithTitle(
                    title = stringResource(R.string.ai_tts_provider),
                    buttons = listOf(
                        ListItem(
                            item = TtsPreferences.PROVIDER_CPU,
                            title = stringResource(R.string.ai_tts_provider_cpu),
                            selected = ttsProvider == TtsPreferences.PROVIDER_CPU
                        ),
                        ListItem(
                            item = TtsPreferences.PROVIDER_NNAPI,
                            title = stringResource(R.string.ai_tts_provider_nnapi),
                            selected = ttsProvider == TtsPreferences.PROVIDER_NNAPI
                        ),
                        ListItem(
                            item = TtsPreferences.PROVIDER_AUTO,
                            title = stringResource(R.string.ai_tts_provider_auto),
                            selected = ttsProvider == TtsPreferences.PROVIDER_AUTO
                        )
                    ),
                    onClick = onTtsProviderChange
                )
                StyledText(
                    text = stringResource(R.string.ai_tts_provider_auto_desc),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                )
                StyledText(
                    text = stringResource(R.string.ai_tts_provider_nnapi_desc),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                    ),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp)
                )
            }
        }

        item(key = "audiobook") {
            SettingsSectionHeader(stringResource(R.string.audiobook_title))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = stringResource(R.string.audiobook_buffer_chapters),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    StyledText(
                        text = if (defaultBufferChapters <= 0) {
                            stringResource(R.string.audiobook_buffer_chapters_unlimited)
                        } else {
                            stringResource(R.string.audiobook_buffer_chapters_value, defaultBufferChapters)
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
                androidx.compose.material3.IconButton(
                    onClick = { onDefaultBufferChaptersChange((defaultBufferChapters - 1).coerceAtLeast(0)) },
                    enabled = defaultBufferChapters > 0
                ) {
                    StyledText("−", style = MaterialTheme.typography.titleLarge)
                }
                androidx.compose.material3.IconButton(
                    onClick = { onDefaultBufferChaptersChange(defaultBufferChapters + 1) }
                ) {
                    StyledText("+", style = MaterialTheme.typography.titleLarge)
                }
            }
        }

        item(key = "hardware-test") {
            SettingsSectionHeader(stringResource(R.string.ai_hardware_ranking_title))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onOpenRanking) {
                    StyledText(
                        text = stringResource(R.string.ai_hardware_ranking),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                TextButton(
                    onClick = { if (!benchmarking) onRunBenchmark() },
                    enabled = !benchmarking
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (benchmarking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.5.dp
                            )
                        }
                        StyledText(
                            text = stringResource(
                                if (benchmarking) R.string.ai_hardware_running
                                else R.string.ai_hardware_run
                            ),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

/** A title, a line of explanation and a switch — same shape as the other tabs' rows. */
@Composable
private fun AdvancedSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            StyledText(text = title, style = MaterialTheme.typography.bodyLarge)
            StyledText(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
        androidx.compose.material3.Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
    }
}
