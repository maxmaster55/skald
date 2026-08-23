/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.ai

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.compute.BackendTrial
import com.skald.data.compute.ComputeReport
import com.skald.data.tts.TtsInstallState
import com.skald.data.tts.TtsPreferences
import com.skald.data.tts.service.ModelDownloadService
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.components.settings.SegmentedButtonWithTitle
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.common.model.ListItem
import com.skald.ui.settings.components.SettingsSectionHeader

/**
 * AI settings, organised by job rather than by model list.
 *
 * It used to be three flat radio lists — two of them over the same catalogue —
 * which told the user what models existed but never what any of them was *for*.
 * Each job now gets one card: what it does, which model does it, whether that
 * model is on the device, and one row to change it. Picking a model happens in a
 * sheet, the way the voice picker already works, so the screen stays the length
 * of its three jobs no matter how many models are installed.
 */
@Composable
fun AiSettingsLayout(
    listState: LazyListState,
    paddingValues: PaddingValues,
    state: AiSettingsState,
    characterModelDownload: TtsInstallState?,
    qaModelDownload: TtsInstallState?,
    searchModelDownload: TtsInstallState?,
    onOpenPicker: (AiJob) -> Unit,
    onDownloadCharacterModel: () -> Unit,
    onDownloadQaModel: () -> Unit,
    onDownloadSearchModel: () -> Unit,
    onDeepScanChange: (Boolean) -> Unit,
    onOnlineMetadataChange: (Boolean) -> Unit,
    onGpuChange: (Boolean) -> Unit,
    onModelPriorityChange: (String) -> Unit,
    onTtsProviderAutoChange: (Boolean) -> Unit,
    onWifiOnlyDownloadsChange: (Boolean) -> Unit,
    onBrowseModels: () -> Unit,
    narrationModels: List<com.skald.ui.settings.voice.TtsModelRow>,
    narrationDownload: ModelDownloadService.TtsDownloadState?,
    onSelectNarrationEngine: (com.skald.domain.tts.TtsEngineId) -> Unit,
    onDownloadNarrationModel: (com.skald.domain.tts.TtsEngineId) -> Unit,
    onCancelNarrationDownload: () -> Unit,
    onDeleteNarrationModel: (com.skald.domain.tts.TtsEngineId) -> Unit,
    computeReports: Map<String, ComputeReport>,
    benchmarking: Boolean,
    onRunBenchmark: () -> Unit,
    onOpenRanking: () -> Unit
) {
    LazyColumnWithScrollbar(
        Modifier
            .fillMaxSize()
            .padding(top = paddingValues.calculateTopPadding()),
        state = listState,
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        item(key = "jobs-header") {
            SettingsSectionHeader(stringResource(R.string.ai_jobs))
        }

        item(key = "model-priority") {
            Column(Modifier.fillMaxWidth()) {
                SegmentedButtonWithTitle(
                    title = stringResource(R.string.ai_model_priority),
                    buttons = listOf(
                        ListItem(
                            item = TtsPreferences.PRIORITY_MANUAL,
                            title = stringResource(R.string.ai_priority_manual),
                            selected = state.modelPriority == TtsPreferences.PRIORITY_MANUAL
                        ),
                        ListItem(
                            item = TtsPreferences.PRIORITY_SPEED,
                            title = stringResource(R.string.ai_priority_speed),
                            selected = state.modelPriority == TtsPreferences.PRIORITY_SPEED
                        ),
                        ListItem(
                            item = TtsPreferences.PRIORITY_QUALITY,
                            title = stringResource(R.string.ai_priority_quality),
                            selected = state.modelPriority == TtsPreferences.PRIORITY_QUALITY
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

        item(key = "job-characters") {
            JobCard(
                title = stringResource(R.string.ai_job_characters),
                description = stringResource(R.string.ai_job_characters_desc),
                modelName = state.characterModel?.model?.displayName,
                installed = state.characterModel?.installed == true,
                bytes = state.characterModel?.model?.bytes ?: 0,
                bytesOnDisk = state.characterModel?.bytesOnDisk ?: 0,
                download = characterModelDownload,
                report = computeReports[state.characterModel?.model?.id],
                onChange = { onOpenPicker(AiJob.CHARACTERS) },
                onDownload = onDownloadCharacterModel
            )
        }

        item(key = "job-questions") {
            JobCard(
                title = stringResource(R.string.ai_job_questions),
                description = stringResource(R.string.ai_job_questions_desc),
                modelName = state.qaModel?.model?.displayName,
                installed = state.qaModel?.installed == true,
                bytes = state.qaModel?.model?.bytes ?: 0,
                bytesOnDisk = state.qaModel?.bytesOnDisk ?: 0,
                // Both LLM jobs share one download slot, so the progress shown
                // here is the same fetch.
                download = qaModelDownload,
                report = computeReports[state.qaModel?.model?.id],
                onChange = { onOpenPicker(AiJob.QUESTIONS) },
                // Its own model, not the character one. The two jobs share a
                // download slot and often the same file, which hid this: the
                // button fetched whatever Characters pointed at, and when that
                // was already on disk it completed instantly and looked dead.
                onDownload = onDownloadQaModel
            )
        }

        item(key = "job-search") {
            JobCard(
                title = stringResource(R.string.ai_job_search),
                description = stringResource(R.string.ai_job_search_desc),
                modelName = state.searchModel?.model?.displayName,
                installed = state.searchModel?.installed == true,
                bytes = state.searchModel?.model?.bytes ?: 0,
                bytesOnDisk = state.searchModel?.bytesOnDisk ?: 0,
                download = searchModelDownload,
                report = computeReports[state.searchModel?.model?.id],
                onChange = { onOpenPicker(AiJob.SEARCH) },
                onDownload = onDownloadSearchModel
            )
        }

        item(key = "job-narration") {
            val selectedRow = narrationModels.firstOrNull { it.selected }
            val activeDownload = narrationDownload
                ?.takeIf { it.engineId == selectedRow?.model?.engineId }
                ?.install
            JobCard(
                title = stringResource(R.string.ai_job_narration),
                description = stringResource(R.string.ai_job_narration_desc),
                modelName = selectedRow?.model?.displayName,
                // A built-in engine (the device's own TTS) has no marker
                // file to check and never will, so it reads back as "not
                // installed" from disk alone — treat it as always installed
                // rather than showing a Download button for a voice that's
                // already there.
                installed = selectedRow?.installed == true || selectedRow?.model?.isBuiltIn == true,
                bytes = selectedRow?.model?.totalDownloadBytes ?: 0,
                bytesOnDisk = selectedRow?.model?.installedBytes ?: 0,
                download = activeDownload,
                report = computeReports[selectedRow?.model?.displayName],
                onChange = { onOpenPicker(AiJob.NARRATION) },
                onDownload = {
                    selectedRow?.model?.engineId?.let(onDownloadNarrationModel)
                }
            )
        }

        item(key = "hardware-test") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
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

        item(key = "compute") {
            val accelerator = state.accelerator
            SettingsSectionHeader(stringResource(R.string.model_backend))
            SettingRow(
                title = stringResource(R.string.ai_gpu),
                subtitle = when {
                    accelerator != null -> stringResource(
                        R.string.model_backend_gpu,
                        accelerator.description.ifBlank { accelerator.name }
                    )
                    // Worth naming rather than reporting a flat "no GPU": the two
                    // inference stacks disagree here, and the user is entitled to
                    // know the GPU works for search even though it cannot take
                    // the generation models.
                    state.tfliteGpuAvailable -> stringResource(R.string.model_backend_gpu_search_only)
                    !state.runtimeAvailable -> stringResource(R.string.model_backend_unavailable)
                    else -> stringResource(R.string.model_backend_none)
                },
                // The stored preference, not the preference ANDed with detection
                // — a switch that reads back off after you turned it on is a bug
                // report waiting to happen.
                checked = state.gpuEnabled,
                enabled = state.gpuUsableAnywhere,
                onChange = onGpuChange
            )
        }

        item(key = "browse") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onBrowseModels)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = stringResource(R.string.model_browser),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    StyledText(
                        text = stringResource(R.string.model_browser_hint),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item(key = "features") {
            SettingsSectionHeader(stringResource(R.string.ai_features))

            SettingRow(
                title = stringResource(R.string.tts_deep_scan),
                subtitle = if (state.characterModelInstalled) {
                    stringResource(R.string.tts_deep_scan_desc)
                } else {
                    stringResource(R.string.ai_deep_scan_requires)
                },
                checked = state.deepScanEnabled && state.characterModelInstalled,
                enabled = state.characterModelInstalled,
                onChange = onDeepScanChange
            )

            SettingRow(
                title = stringResource(R.string.ai_online_metadata),
                subtitle = stringResource(R.string.ai_online_metadata_desc),
                checked = state.onlineMetadataEnabled,
                onChange = onOnlineMetadataChange
            )

            SettingRow(
                title = stringResource(R.string.ai_tts_auto_provider),
                subtitle = stringResource(R.string.ai_tts_auto_provider_desc),
                checked = state.ttsProviderAuto,
                onChange = onTtsProviderAutoChange
            )

            SettingRow(
                title = stringResource(R.string.ai_wifi_only_downloads),
                subtitle = stringResource(R.string.ai_wifi_only_downloads_desc),
                checked = state.wifiOnlyDownloads,
                onChange = onWifiOnlyDownloadsChange
            )
        }

        item(key = "storage-note") {
            StyledText(
                text = stringResource(R.string.ai_storage_note),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

/**
 * One job: what it does, which model does it, and its state on disk.
 *
 * The download button lives on the card rather than in the picker because that
 * is where the user learns the model is missing.
 */
@Composable
private fun JobCard(
    title: String,
    description: String,
    modelName: String?,
    installed: Boolean,
    bytes: Long,
    bytesOnDisk: Long,
    download: TtsInstallState?,
    report: ComputeReport?,
    onChange: () -> Unit,
    onDownload: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            StyledText(text = title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            StyledText(
                text = description,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onChange),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = modelName ?: stringResource(R.string.ai_model_none),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1
                    )
                    StyledText(
                        text = when {
                            installed && bytesOnDisk > 0 ->
                                stringResource(R.string.ai_model_installed) +
                                    " · ${bytesOnDisk / 1_000_000} MB"

                            installed -> stringResource(R.string.ai_model_installed)
                            bytes > 0 -> stringResource(R.string.ai_model_not_installed) +
                                " · ${bytes / 1_000_000} MB"

                            else -> stringResource(R.string.ai_model_not_installed)
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = if (installed) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        maxLines = 1
                    )
                }
                TextButton(onClick = onChange) {
                    StyledText(stringResource(R.string.tts_change_voice))
                }
            }

            if (download is TtsInstallState.Downloading) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { download.fraction },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                StyledText(
                    text = "${download.bytesRead / 1_000_000} / " +
                        "${download.totalBytes / 1_000_000} MB",
                    style = MaterialTheme.typography.labelSmall
                )
            } else if (!installed) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDownload) {
                        StyledText(stringResource(R.string.ai_download))
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            val statusText = when {
                report?.speedup != null ->
                    "${report.chosen.name} · ${"%.1f".format(report.speedup)}x"

                report != null -> report.chosen.name
                else -> stringResource(R.string.ai_hardware_untested)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StyledText(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (report?.accelerated == true) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                )
                Spacer(Modifier.weight(1f))
                Icon(
                    imageVector = Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .graphicsLayer { rotationZ = if (expanded) 180f else 0f }
                )
            }

            if (expanded && report != null) {
                Spacer(Modifier.height(4.dp))
                Column(Modifier.fillMaxWidth()) {
                    report.trials.forEach { trial ->
                        TrialRow(trial = trial)
                    }
                }
            }
        }
    }
}

/** A title, a line of explanation and a switch — the shape used three times here. */
@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onChange(!checked) }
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
        Spacer(Modifier.size(12.dp))
        Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
    }
}

/** One backend trial line: backend name + ms/op or status. */
@Composable
private fun TrialRow(trial: BackendTrial) {
    val (valueText, valueColor) = when {
        trial.msPerOp != null -> {
            "${"%.1f".format(trial.msPerOp)} ms" to MaterialTheme.colorScheme.onSurface
        }
        else -> {
            trial.status.name to MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        StyledText(
            text = trial.backend.name,
            style = MaterialTheme.typography.bodyMedium
        )
        Column(horizontalAlignment = Alignment.End) {
            StyledText(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = valueColor
                ),
                maxLines = 1
            )
            // Shown for a backend that ran too, not only for one that didn't:
            // a GPU that lost by 3x has a reason, and the number alone hides it.
            if (trial.note.isNotBlank()) {
                StyledText(
                    text = trial.note,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    maxLines = 3
                )
            }
        }
    }
}
