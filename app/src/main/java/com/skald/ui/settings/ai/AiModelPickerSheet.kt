/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.llm.isLiteRtLmModel
import com.skald.data.analysis.EmbeddingChoice
import com.skald.data.compute.ComputeReport
import com.skald.data.embeddings.Accelerator
import com.skald.data.models.LlmModel
import com.skald.data.tts.TtsInstallState
import com.skald.data.tts.service.ModelDownloadService
import com.skald.domain.tts.TtsEngineId
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.settings.voice.TtsModelRow

/**
 * Choose the model for one job.
 *
 * A sheet rather than an inline list, for the same reason the voice picker is
 * one: the catalogue grows every time someone adds a model from the Hub, and a
 * settings screen whose length tracks the number of installed models is a
 * settings screen nobody can navigate.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiModelPickerSheet(
    job: AiJob,
    state: AiSettingsState,
    onSelectLlm: (LlmModel) -> Unit,
    onSelectEmbedding: (EmbeddingChoice) -> Unit,
    onDeleteLlm: (LlmModel) -> Unit,
    onDeleteEmbedding: (EmbeddingChoice) -> Unit,
    onDismiss: () -> Unit,
    narrationModels: List<TtsModelRow> = emptyList(),
    narrationDownload: ModelDownloadService.TtsDownloadState? = null,
    computeReports: Map<String, ComputeReport> = emptyMap(),
    onSelectNarrationEngine: (TtsEngineId) -> Unit = {},
    onDownloadNarrationModel: (TtsEngineId) -> Unit = {},
    onCancelNarrationDownload: () -> Unit = {},
    onDeleteNarrationModel: (TtsEngineId) -> Unit = {},
    onResetDecisionModel: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Generation models (llama.cpp) only run on CPU. Embedding models carry
    // their own accelerator set via EmbeddingChoice.
    val llmAccelerators = setOf(Accelerator.CPU)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxHeight(0.85f)) {
            StyledText(
                text = stringResource(
                    when (job) {
                        AiJob.CHARACTERS -> R.string.ai_job_characters
                        AiJob.DECISIONS -> R.string.ai_job_decisions
                        AiJob.QUESTIONS -> R.string.ai_job_questions
                        AiJob.SEARCH -> R.string.ai_job_search
                        AiJob.NARRATION -> R.string.ai_job_narration
                    }
                ),
                modifier = Modifier.padding(horizontal = 24.dp),
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(12.dp))

            LazyColumn(Modifier.fillMaxWidth()) {
                if (job == AiJob.NARRATION) {
                    items(narrationModels, key = { "narration-${it.model.engineId.name}" }) { row ->
                        val active = narrationDownload?.engineId == row.model.engineId
                        NarrationModelCard(
                            row = row,
                            install = if (active) narrationDownload?.install else null,
                            report = computeReports[row.model.displayName],
                            onSelect = {
                                onSelectNarrationEngine(row.model.engineId)
                                onDismiss()
                            },
                            onDownload = { onDownloadNarrationModel(row.model.engineId) },
                            onCancel = onCancelNarrationDownload,
                            onDelete = { onDeleteNarrationModel(row.model.engineId) }
                        )
                    }
                } else if (job == AiJob.SEARCH) {
                    items(state.embeddingModels, key = { it.model.id }) { row ->
                        PickerRow(
                            name = row.model.displayName,
                            description = row.model.description,
                            installed = row.installed,
                            bytes = row.model.bytes,
                            bytesOnDisk = row.bytesOnDisk,
                            selected = row.model.id == state.searchModelId,
                            deletable = row.installed && row.model.requiresDownload,
                            accelerators = row.model.accelerators,
                            onSelect = {
                                onSelectEmbedding(row.model)
                                onDismiss()
                            },
                            onDelete = { onDeleteEmbedding(row.model) }
                        )
                    }
                } else {
                    val selectedId = when (job) {
                        AiJob.CHARACTERS -> state.characterModelId
                        // Nothing in the list is selected while following.
                        AiJob.DECISIONS ->
                            if (state.decisionFollowsCharacters) "" else state.decisionModelId
                        else -> state.qaModelId
                    }
                    if (job == AiJob.DECISIONS) {
                        item(key = "same-as-characters") {
                            val followed = state.characterModel
                            SameAsCharactersRow(
                                selected = state.decisionFollowsCharacters,
                                currentName = followed?.model?.displayName,
                                onSelect = {
                                    onResetDecisionModel()
                                    onDismiss()
                                }
                            )
                        }
                    }
                    // Quick decisions read per-option scores from llama.cpp. A
                    // LiteRT bundle can only generate text, so offering one here
                    // would let the user pick a model that silently never decides.
                    val rows = if (job == AiJob.DECISIONS) {
                        state.llmModels.filterNot { java.io.File(it.model.fileName).isLiteRtLmModel() }
                    } else {
                        state.llmModels
                    }
                    items(rows, key = { it.model.id }) { row ->
                        PickerRow(
                            name = row.model.displayName,
                            description = row.model.description,
                            installed = row.installed,
                            bytes = row.model.bytes,
                            bytesOnDisk = row.bytesOnDisk,
                            selected = row.model.id == selectedId,
                            deletable = row.installed || row.model.userAdded,
                            accelerators = llmAccelerators,
                            onSelect = {
                                onSelectLlm(row.model)
                                onDismiss()
                            },
                            onDelete = { onDeleteLlm(row.model) }
                        )
                    }
                }
            }
        }
    }
}

/** The first row of the Quick decisions picker: reuse whatever Characters uses. */
@Composable
private fun SameAsCharactersRow(
    selected: Boolean,
    currentName: String?,
    onSelect: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 8.dp)
        ) {
            StyledText(
                text = stringResource(R.string.ai_model_same_as_characters),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2
            )
            StyledText(
                text = if (currentName != null) {
                    stringResource(R.string.ai_model_same_as_characters_now, currentName)
                } else {
                    stringResource(R.string.ai_model_same_as_characters_desc)
                },
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 2
            )
        }
    }
}

@Composable
private fun PickerRow(
    name: String,
    description: String,
    installed: Boolean,
    bytes: Long,
    bytesOnDisk: Long,
    selected: Boolean,
    deletable: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    accelerators: Set<Accelerator> = emptySet()
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 8.dp)
        ) {
            StyledText(text = name, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
            // What the model *can* reach, not what it will end up using: the
            // engines time each backend against the CPU at load and keep the
            // winner, which is frequently the CPU. Promising "runs on the NPU"
            // here would be a claim this screen cannot honour.
            if (accelerators.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    accelerators.sorted().forEach { accelerator ->
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            StyledText(
                                text = stringResource(
                                    when (accelerator) {
                                        Accelerator.CPU -> R.string.model_can_use_cpu
                                        Accelerator.NPU -> R.string.model_can_use_npu
                                        Accelerator.GPU -> R.string.model_can_use_gpu
                                    }
                                ),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            )
                        }
                    }
                }
            }
            StyledText(
                text = description,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 2
            )
            StyledText(
                text = when {
                    installed && bytesOnDisk > 0 ->
                        stringResource(R.string.ai_model_installed) +
                            " · ${bytesOnDisk / 1_000_000} MB"

                    installed -> stringResource(R.string.ai_model_installed)
                    bytes > 0 -> "${bytes / 1_000_000} MB"
                    else -> stringResource(R.string.ai_model_not_installed)
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    color = if (installed) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
        if (deletable) {
            TextButton(onClick = onDelete) {
                StyledText(stringResource(R.string.ai_delete_model))
            }
        }
    }
}
