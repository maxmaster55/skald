/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("FunctionName")

package com.skald.ui.start

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.skald.data.models.LlmModel
import com.skald.data.tts.TtsInstallState
import com.skald.data.tts.service.ModelDownloadService
import com.skald.presentation.start.RecommendedModelUi
import com.skald.presentation.start.StartModel
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.settings.components.SettingsSubcategoryTitle

/**
 * The "Recommended AI models" setup step: the short list that makes Ask &
 * analysis work out of the box, each row downloading through the exact same
 * service and progress flows the AI settings screen uses.
 */
@Composable
fun StartAiModels(
    model: StartModel,
    navigateForward: () -> Unit
) {
    val models by model.recommendedModels.collectAsStateWithLifecycle()
    val searchDownload by ModelDownloadService.searchModelState.collectAsStateWithLifecycle()
    val generationDownload by ModelDownloadService.deepScanState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // A finished download flips its row from Download to Installed; the
    // filesystem cannot be observed, so nudge the list when one lands.
    LaunchedEffect(searchDownload, generationDownload) {
        if (searchDownload is TtsInstallState.Installed ||
            generationDownload?.second is TtsInstallState.Installed
        ) {
            model.refreshModels()
        }
    }

    StartSettingsScaffold(navigateForward = navigateForward) {
        StartSettingsLayout {
            StartAiModelsItems(
                models = models,
                searchDownload = searchDownload,
                generationDownload = generationDownload,
                onDownloadEmbeddings = { ModelDownloadService.downloadSearchModel(context) },
                onDownloadGeneration = { ModelDownloadService.downloadModel(context, it) },
                onCancelDownload = { ModelDownloadService.cancel(context) }
            )
        }
    }
}

fun LazyListScope.StartAiModelsItems(
    models: List<RecommendedModelUi>,
    searchDownload: TtsInstallState?,
    generationDownload: Pair<String, TtsInstallState>?,
    onDownloadEmbeddings: () -> Unit,
    onDownloadGeneration: (LlmModel) -> Unit,
    onCancelDownload: () -> Unit
) {
    item {
        Spacer(modifier = Modifier.height(16.dp))
    }

    item {
        SettingsSubcategoryTitle(
            title = "Recommended AI models",
            color = MaterialTheme.colorScheme.secondary
        )
    }

    item {
        Spacer(modifier = Modifier.height(8.dp))
    }

    items(models, key = { it.id }) { row ->
        RecommendedModelCard(
            row = row,
            install = if (row.llm != null) {
                generationDownload?.takeIf { it.first == row.llm.id }?.second
            } else {
                searchDownload
            },
            onDownload = {
                row.llm?.let(onDownloadGeneration) ?: onDownloadEmbeddings()
            },
            onCancel = onCancelDownload
        )
    }

    item {
        Spacer(modifier = Modifier.height(8.dp))
    }
}

/**
 * One recommended model, styled after the job cards of the AI settings screen.
 * The action button doubles as Cancel while a download is in flight — there is
 * exactly one download slot, so cancelling is unambiguous.
 */
@Composable
private fun RecommendedModelCard(
    row: RecommendedModelUi,
    install: TtsInstallState?,
    onDownload: () -> Unit,
    onCancel: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            StyledText(text = row.name, style = MaterialTheme.typography.titleMedium)
            StyledText(
                text = if (row.required) "Required for Ask & analysis" else "Optional",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = if (row.required) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            Spacer(Modifier.height(2.dp))
            StyledText(
                text = row.description,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )

            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StyledText(
                    text = when {
                        row.installed -> stringResource(R.string.ai_model_installed) +
                            " · ${row.bytes / 1_000_000} MB"

                        row.bytes > 0 -> stringResource(R.string.ai_model_not_installed) +
                            " · ${row.bytes / 1_000_000} MB"

                        else -> stringResource(R.string.ai_model_not_installed)
                    },
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = if (row.installed) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    maxLines = 1
                )
                when {
                    install is TtsInstallState.Downloading ->
                        TextButton(onClick = onCancel) {
                            StyledText(stringResource(R.string.cancel))
                        }

                    !row.installed ->
                        TextButton(onClick = onDownload) {
                            StyledText(stringResource(R.string.ai_download))
                        }
                }
            }

            when (install) {
                is TtsInstallState.Downloading -> {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { install.fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    StyledText(
                        text = "${install.bytesRead / 1_000_000} / " +
                            "${install.totalBytes / 1_000_000} MB",
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                is TtsInstallState.Extracting -> {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    StyledText(
                        text = stringResource(id = R.string.tts_download_extracting),
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                is TtsInstallState.Failed -> {
                    Spacer(Modifier.height(8.dp))
                    StyledText(
                        text = stringResource(id = R.string.tts_download_failed),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.error
                        )
                    )
                }

                else -> Unit
            }
        }
    }
}
