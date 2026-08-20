/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.compute.ComputeReport
import com.skald.data.tts.TtsInstallState
import com.skald.data.tts.service.ModelDownloadService
import com.skald.domain.tts.TtsEngineId
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.settings.components.SettingsSectionHeader
import com.skald.ui.settings.voice.TtsModelRow
import kotlin.math.roundToInt

/**
 * Which narration engine/model reads a book aloud, moved here from the Voice
 * tab so every job's model — characters, questions, search, and now narration
 * — is chosen from the same place. The Voice tab keeps only what happens once
 * a model is already selected: which voice, how fast, how it sounds.
 */
fun LazyListScope.NarrationModelSection(
    models: List<TtsModelRow>,
    download: ModelDownloadService.TtsDownloadState?,
    computeReports: Map<String, ComputeReport>,
    onSelectEngine: (TtsEngineId) -> Unit,
    onDownload: (TtsEngineId) -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteModel: (TtsEngineId) -> Unit
) {
    item(key = "narration-model-header") {
        SettingsSectionHeader(stringResource(id = R.string.tts_model))
    }

    items(models, key = { "narration-${it.model.engineId.name}" }) { row ->
        val active = download?.engineId == row.model.engineId
        NarrationModelCard(
            row = row,
            install = if (active) download?.install else null,
            // Published by TtsEngineProvider.probeSpeech, keyed the same way
            // the AI tab's own job cards key into this map — by the model's
            // display name, since that is what a SPEECH ComputeReport is
            // filed under.
            report = computeReports[row.model.displayName],
            onSelect = { onSelectEngine(row.model.engineId) },
            onDownload = { onDownload(row.model.engineId) },
            onCancel = onCancelDownload,
            onDelete = { onDeleteModel(row.model.engineId) }
        )
    }
}

@Composable
private fun NarrationModelCard(
    row: TtsModelRow,
    install: TtsInstallState?,
    report: ComputeReport?,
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

            // The catalog used to print a fixed "0.14x realtime" style figure
            // here — a number that came from wherever that engine's author
            // benchmarked it, not from this phone. That claim is only honest
            // once "Run hardware test" (below) has actually timed this model
            // on this device, via the same SPEECH job the AI tab's other
            // cards report on. Until then this says so plainly instead of
            // repeating a number that may have nothing to do with what this
            // hardware can do.
            val measuredMs = report?.winner?.msPerOp
            StyledText(
                text = if (measuredMs != null) {
                    stringResource(R.string.tts_measured_latency, measuredMs.roundToInt())
                } else {
                    stringResource(R.string.ai_hardware_untested)
                },
                style = MaterialTheme.typography.labelMedium.copy(
                    color = if (measuredMs != null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            )

            if (!model.isBuiltIn) {
                StyledText(
                    text = "${model.totalDownloadBytes / 1_000_000} MB · ${model.license}",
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
