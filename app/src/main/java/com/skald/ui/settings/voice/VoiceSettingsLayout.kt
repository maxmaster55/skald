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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.tts.TtsInstallState
import com.skald.data.tts.service.TtsDownloadService
import com.skald.domain.tts.TtsEngineId
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.common.components.common.StyledText

/**
 * Narration settings: which model, which voice, how fast, and when to stop.
 *
 * Models are listed with their real cost — download size and whether they can
 * actually keep ahead of playback — because that trade-off is the whole
 * decision, and hiding it behind a name would leave people picking the
 * best-sounding option and wondering why audio stalls.
 */
@Composable
fun VoiceSettingsLayout(
    listState: LazyListState,
    paddingValues: PaddingValues,
    state: VoiceSettingsState,
    download: TtsDownloadService.TtsDownloadState?,
    onSelectEngine: (TtsEngineId) -> Unit,
    onDownload: (TtsEngineId) -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: (TtsEngineId) -> Unit,
    onSelectVoice: (Int) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onSleepTimerChange: (Int) -> Unit,
    onCharacterVoicesChange: (Boolean) -> Unit,
    onDeepScanChange: (Boolean) -> Unit,
    onDownloadDeepScanModel: () -> Unit
) {
    LazyColumnWithScrollbar(
        Modifier
            .fillMaxSize()
            .padding(top = paddingValues.calculateTopPadding()),
        state = listState,
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        item {
            SectionHeader(stringResource(id = R.string.tts_model))
        }

        items(state.models, key = { it.model.engineId.name }) { row ->
            val active = download?.engineId == row.model.engineId
            ModelCard(
                row = row,
                install = if (active) download?.install else null,
                onSelect = { onSelectEngine(row.model.engineId) },
                onDownload = { onDownload(row.model.engineId) },
                onCancel = onCancelDownload,
                onDelete = { onDeleteModel(row.model.engineId) }
            )
        }

        if (state.voices.size > 1 || state.loadingVoices) {
            item {
                SectionHeader(stringResource(id = R.string.tts_voice))
            }
        }

        if (state.loadingVoices) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        }

        // A model can expose a hundred speakers; the list is the picker rather
        // than a dropdown so it stays scrollable on a phone.
        items(state.voices, key = { it.id }) { voice ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onSelectVoice(voice.id) }
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = voice.id == state.selectedVoiceId,
                    onClick = { onSelectVoice(voice.id) }
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    StyledText(
                        text = voice.displayName,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    StyledText(
                        text = voice.language,
                        style = MaterialTheme.typography.bodySmall
                            .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                }
            }
        }

        item {
            SectionHeader(stringResource(id = R.string.tts_speed))
            Column(Modifier.padding(horizontal = 20.dp)) {
                StyledText(
                    text = "%.2fx".format(state.speed),
                    style = MaterialTheme.typography.bodyMedium
                        .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
                Slider(
                    value = state.speed,
                    onValueChange = onSpeedChange,
                    valueRange = 0.5f..3.0f,
                    // Quarter-step increments: finer than that is fiddly on a
                    // touch target and nobody can hear the difference.
                    steps = 9
                )
            }
        }

        item {
            SectionHeader(stringResource(id = R.string.tts_character_voices))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onCharacterVoicesChange(!state.characterVoices) }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = stringResource(id = R.string.tts_character_voices),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    StyledText(
                        text = stringResource(id = R.string.tts_character_voices_desc),
                        style = MaterialTheme.typography.bodySmall
                            .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                }
                androidx.compose.material3.Switch(
                    checked = state.characterVoices,
                    onCheckedChange = onCharacterVoicesChange
                )
            }
        }

        if (state.characterVoices) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = state.deepScanModelInstalled) {
                            onDeepScanChange(!state.deepScan)
                        }
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        StyledText(
                            text = stringResource(id = R.string.tts_deep_scan),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        StyledText(
                            text = stringResource(id = R.string.tts_deep_scan_desc),
                            style = MaterialTheme.typography.bodySmall
                                .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = state.deepScan && state.deepScanModelInstalled,
                        enabled = state.deepScanModelInstalled,
                        onCheckedChange = onDeepScanChange
                    )
                }

                if (!state.deepScanModelInstalled) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.Start
                    ) {
                        TextButton(onClick = onDownloadDeepScanModel) {
                            StyledText(stringResource(id = R.string.tts_deep_scan_download))
                        }
                    }
                } else {
                    StyledText(
                        text = stringResource(id = R.string.tts_deep_scan_ready),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium
                            .copy(color = MaterialTheme.colorScheme.primary)
                    )
                }
            }
        }

        item {
            SectionHeader(stringResource(id = R.string.tts_sleep_timer))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SLEEP_TIMER_OPTIONS.forEach { minutes ->
                    FilterChip(
                        selected = state.sleepTimerMinutes == minutes,
                        onClick = { onSleepTimerChange(minutes) },
                        label = {
                            StyledText(
                                if (minutes == 0) stringResource(id = R.string.off)
                                else "${minutes}m"
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelCard(
    row: TtsModelRow,
    install: TtsInstallState?,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val model = row.model
    Card(
        onClick = { if (row.installed) onSelect() },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (row.selected) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = row.selected,
                    enabled = row.installed,
                    onClick = onSelect
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = model.displayName,
                        style = MaterialTheme.typography.titleMedium
                    )
                    StyledText(
                        text = model.summary,
                        style = MaterialTheme.typography.bodySmall
                            .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            StyledText(
                text = stringResource(
                    if (model.keepsUpWithPlayback) R.string.tts_realtime_ok
                    else R.string.tts_realtime_slow
                ),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = if (model.keepsUpWithPlayback) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error
                )
            )

            if (!model.isBuiltIn) {
                StyledText(
                    text = "${model.totalDownloadBytes / 1_000_000} MB · " +
                        "${"%.2f".format(model.realTimeFactor)}x realtime · ${model.license}",
                    style = MaterialTheme.typography.labelSmall
                        .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                )
            }

            when (install) {
                is TtsInstallState.Downloading -> {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { install.fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StyledText(
                            text = "${install.bytesRead / 1_000_000} / " +
                                "${install.totalBytes / 1_000_000} MB",
                            style = MaterialTheme.typography.labelSmall
                        )
                        TextButton(onClick = onCancel) {
                            StyledText(stringResource(id = R.string.cancel))
                        }
                    }
                }

                is TtsInstallState.Extracting -> {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    StyledText(
                        text = stringResource(id = R.string.tts_download_extracting),
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                is TtsInstallState.Failed -> {
                    Spacer(Modifier.height(8.dp))
                    StyledText(
                        text = stringResource(id = R.string.tts_download_failed),
                        style = MaterialTheme.typography.labelMedium
                            .copy(color = MaterialTheme.colorScheme.error)
                    )
                    TextButton(onClick = onDownload) {
                        StyledText(stringResource(id = R.string.tts_download))
                    }
                }

                else -> {
                    // Built-in voices have nothing to download or delete.
                    if (!model.isBuiltIn) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            if (row.installed) {
                                TextButton(onClick = onDelete) {
                                    StyledText(stringResource(id = R.string.tts_delete_model))
                                }
                            } else {
                                TextButton(onClick = onDownload) {
                                    StyledText(stringResource(id = R.string.tts_download))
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
private fun SectionHeader(text: String) {
    StyledText(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleSmall
            .copy(color = MaterialTheme.colorScheme.primary)
    )
}

private val SLEEP_TIMER_OPTIONS = listOf(0, 15, 30, 45, 60)
