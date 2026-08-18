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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.models.LlmModel
import com.skald.data.tts.TtsInstallState
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.settings.components.SettingsSectionHeader

/**
 * AI settings: the optional on-device models, and the features that need them.
 *
 * Every model here is opt-in and deletable, and the screen leads with what that
 * costs — download size while it is a prospect, disk usage once it is installed.
 * A user who never wants any of this should be able to see, in one place, that
 * they have none of it and are giving up nothing they are using.
 */
@Composable
fun AiSettingsLayout(
    listState: LazyListState,
    paddingValues: PaddingValues,
    state: AiSettingsState,
    characterModelDownload: TtsInstallState?,
    searchModelDownload: TtsInstallState?,
    onDeepScanChange: (Boolean) -> Unit,
    onSelectModel: (LlmModel) -> Unit,
    onDownloadModel: (String) -> Unit,
    onDeleteModel: (LlmModel) -> Unit,
    onBrowseModels: () -> Unit,
    onCharacterImagesChange: (Boolean) -> Unit,
    onOnlineMetadataChange: (Boolean) -> Unit,
    onDownloadSearchModel: () -> Unit,
    onDeleteSearchModel: () -> Unit
) {
    LazyColumnWithScrollbar(
        Modifier
            .fillMaxSize()
            .padding(top = paddingValues.calculateTopPadding()),
        state = listState,
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        item {
            val accelerator = state.accelerator
            SettingsSectionHeader(stringResource(id = R.string.model_backend))
            StyledText(
                text = when {
                    !state.runtimeAvailable -> stringResource(R.string.model_backend_unavailable)
                    accelerator != null -> stringResource(
                        R.string.model_backend_gpu,
                        accelerator.description.ifBlank { accelerator.name }
                    )
                    else -> stringResource(R.string.model_backend_cpu)
                },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = if (accelerator != null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }

        item {
            SettingsSectionHeader(stringResource(id = R.string.ai_models))
            StyledText(
                text = stringResource(id = R.string.ai_storage_note),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall
                    .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
            )
        }

        state.models.forEach { modelUi ->
            item(key = modelUi.model.id) {
                DeepScanModelCard(
                    modelUi = modelUi,
                    download = characterModelDownload,
                    onSelect = { onSelectModel(modelUi.model) },
                    onDownload = { onDownloadModel(modelUi.model.id) },
                    onDelete = { onDeleteModel(modelUi.model) }
                )
            }
        }

        item {
            ModelCard(
                title = stringResource(id = R.string.ai_search_model_title),
                description = stringResource(id = R.string.ai_search_model_desc),
                installed = state.searchModelInstalled,
                sizeOnDisk = state.searchModelBytes,
                download = searchModelDownload,
                onDownload = onDownloadSearchModel,
                onDelete = onDeleteSearchModel
            )
        }

        item {
            // The two built-in models are a curated default, not a ceiling.
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onBrowseModels() }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = stringResource(id = R.string.model_browser),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    StyledText(
                        text = stringResource(id = R.string.model_browser_hint),
                        style = MaterialTheme.typography.bodySmall
                            .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SettingsSectionHeader(stringResource(id = R.string.ai_features))

            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = state.selectedModelInstalled) {
                        onDeepScanChange(!state.deepScanEnabled)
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
                        text = if (state.selectedModelInstalled) {
                            stringResource(id = R.string.tts_deep_scan_desc)
                        } else {
                            stringResource(id = R.string.ai_deep_scan_requires)
                        },
                        style = MaterialTheme.typography.bodySmall
                            .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                }
                Switch(
                    checked = state.deepScanEnabled && state.selectedModelInstalled,
                    enabled = state.selectedModelInstalled,
                    onCheckedChange = onDeepScanChange
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onCharacterImagesChange(!state.characterImagesEnabled) }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = stringResource(id = R.string.ai_character_images),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    StyledText(
                        text = stringResource(id = R.string.ai_character_images_desc),
                        style = MaterialTheme.typography.bodySmall
                            .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                }
                Switch(
                    checked = state.characterImagesEnabled,
                    onCheckedChange = onCharacterImagesChange
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOnlineMetadataChange(!state.onlineMetadataEnabled) }
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = stringResource(id = R.string.ai_online_metadata),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    StyledText(
                        text = stringResource(id = R.string.ai_online_metadata_desc),
                        style = MaterialTheme.typography.bodySmall
                            .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                }
                Switch(
                    checked = state.onlineMetadataEnabled,
                    onCheckedChange = onOnlineMetadataChange
                )
            }
        }
    }
}

@Composable
private fun DeepScanModelCard(
    modelUi: DeepScanModelUi,
    download: TtsInstallState?,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (modelUi.selected) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onSelect),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = modelUi.selected,
                    onClick = onSelect
                )
                Spacer(Modifier.size(4.dp))
                Column(Modifier.weight(1f)) {
                    StyledText(
                        text = modelUi.model.displayName,
                        style = MaterialTheme.typography.titleMedium
                    )
                    StyledText(
                        text = modelUi.model.description + " · " +
                            (modelUi.model.bytes / 1_000_000) + " MB",
                        style = MaterialTheme.typography.bodySmall
                            .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            when {
                download is TtsInstallState.Downloading -> {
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
                }

                modelUi.installed -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StyledText(
                            text = stringResource(id = R.string.ai_model_installed) +
                                if (modelUi.bytesOnDisk > 0) {
                                    " · ${modelUi.bytesOnDisk / 1_000_000} MB"
                                } else "",
                            style = MaterialTheme.typography.labelMedium
                                .copy(color = MaterialTheme.colorScheme.primary)
                        )
                        TextButton(onClick = onDelete) {
                            StyledText(stringResource(id = R.string.ai_delete_model))
                        }
                    }
                }

                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StyledText(
                            text = if (download is TtsInstallState.Failed) {
                                stringResource(id = R.string.tts_download_failed)
                            } else {
                                stringResource(id = R.string.ai_model_not_installed)
                            },
                            style = MaterialTheme.typography.labelMedium
                                .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                        )
                        TextButton(onClick = onDownload) {
                            StyledText(stringResource(id = R.string.ai_download))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelCard(
    title: String,
    description: String,
    installed: Boolean,
    sizeOnDisk: Long,
    download: TtsInstallState?,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (installed) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            StyledText(text = title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            StyledText(
                text = description,
                style = MaterialTheme.typography.bodySmall
                    .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
            )
            Spacer(Modifier.height(8.dp))

            when {
                download is TtsInstallState.Downloading -> {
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
                }

                installed -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StyledText(
                            text = stringResource(id = R.string.ai_model_installed) +
                                if (sizeOnDisk > 0) " · ${sizeOnDisk / 1_000_000} MB" else "",
                            style = MaterialTheme.typography.labelMedium
                                .copy(color = MaterialTheme.colorScheme.primary)
                        )
                        TextButton(onClick = onDelete) {
                            StyledText(stringResource(id = R.string.ai_delete_model))
                        }
                    }
                }

                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StyledText(
                            text = if (download is TtsInstallState.Failed) {
                                stringResource(id = R.string.tts_download_failed)
                            } else {
                                stringResource(id = R.string.ai_model_not_installed)
                            },
                            style = MaterialTheme.typography.labelMedium
                                .copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                        )
                        TextButton(onClick = onDownload) {
                            StyledText(stringResource(id = R.string.ai_download))
                        }
                    }
                }
            }
        }
    }
}
