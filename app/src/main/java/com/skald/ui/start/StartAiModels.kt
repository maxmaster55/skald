/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("FunctionName")

package com.skald.ui.start

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.R
import com.skald.data.models.LlmModel
import com.skald.data.tts.TtsInstallState
import com.skald.data.tts.service.ModelDownloadService
import com.skald.presentation.start.AiSetupUi
import com.skald.presentation.start.DecisionChoice
import com.skald.presentation.start.SearchChoice
import com.skald.presentation.start.StartModel
import com.skald.presentation.start.VoiceChoice
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.settings.components.SettingsSubcategoryTitle

/**
 * The "Set up AI" step: four required questions, each answered by picking one
 * card. Continue stays locked until all four have an answer; a download that
 * has started counts as answered, so waiting for one never blocks the user.
 *
 * Downloads run through the exact same service and progress flows the AI
 * settings screen uses. The service has a single download slot and ignores a
 * request made while it is busy, so several picks are queued here and started
 * one after another as the slot frees up.
 */
@Composable
fun StartAiModels(
    model: StartModel,
    navigateForward: () -> Unit
) {
    val ui by model.aiSetup.collectAsStateWithLifecycle()
    val searchDownload by ModelDownloadService.searchModelState.collectAsStateWithLifecycle()
    val generationDownload by ModelDownloadService.deepScanState.collectAsStateWithLifecycle()
    val voiceDownload by ModelDownloadService.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val voiceInstall = voiceDownload
        ?.takeIf { it.engineId == StartModel.RECOMMENDED_VOICE }?.install
    val busy = searchDownload.isActive() ||
        generationDownload?.second.isActive() ||
        voiceDownload?.install.isActive()

    // A finished download flips its card to Installed; the filesystem cannot be
    // observed, so nudge the state when one lands.
    LaunchedEffect(searchDownload, generationDownload, voiceInstall) {
        if (searchDownload is TtsInstallState.Installed ||
            generationDownload?.second is TtsInstallState.Installed ||
            voiceInstall is TtsInstallState.Installed
        ) {
            model.refreshModels()
        }
    }

    // Starts whatever the answers want next once the download slot is free. A
    // wanted item whose state is still null has never been tried; a Failed one
    // is left for the user to retry by tapping its card again.
    LaunchedEffect(ui, busy, searchDownload, generationDownload, voiceInstall) {
        val current = ui ?: return@LaunchedEffect
        if (busy) return@LaunchedEffect
        val llm = current.selectedLlm
        when {
            current.search == SearchChoice.DOWNLOAD && !current.searchInstalled &&
                searchDownload == null ->
                ModelDownloadService.downloadSearchModel(context)

            llm != null && !llm.installed && generationDownload?.first != llm.model.id ->
                ModelDownloadService.downloadModel(context, llm.model)

            current.voice == VoiceChoice.NEURAL && !current.voiceInstalled &&
                voiceInstall == null ->
                ModelDownloadService.start(context, StartModel.RECOMMENDED_VOICE)
        }
    }

    val finish = {
        model.finishSetup()
        navigateForward()
    }
    // POST_NOTIFICATIONS is a runtime permission on Android 13+; without it the
    // download/analysis/narration foreground notifications are all hidden. Asked
    // here, once setup is done and the user is about to start those jobs. The
    // answer never blocks setup: it continues whether granted or denied.
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { finish() }

    StartSettingsScaffold(
        navigateForward = {
            val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            if (needsPermission) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                finish()
            }
        },
        continueEnabled = ui?.complete == true
    ) {
        StartSettingsLayout {
            ui?.let { current ->
                StartAiSetupItems(
                    ui = current,
                    searchInstall = searchDownload,
                    llmInstall = generationDownload,
                    voiceInstall = voiceInstall,
                    busy = busy,
                    context = context,
                    onSearch = model::chooseSearch,
                    onLlm = model::chooseLlm,
                    onNoLlm = model::chooseNoLlm,
                    onDecision = model::chooseDecision,
                    onVoice = model::chooseVoice,
                    onCancel = {
                        ModelDownloadService.cancel(context)
                        model.downloadsCancelled()
                    }
                )
            }
        }
    }
}

private fun TtsInstallState?.isActive(): Boolean =
    this is TtsInstallState.Downloading || this is TtsInstallState.Extracting

@Suppress("LongParameterList")
fun LazyListScope.StartAiSetupItems(
    ui: AiSetupUi,
    searchInstall: TtsInstallState?,
    llmInstall: Pair<String, TtsInstallState>?,
    voiceInstall: TtsInstallState?,
    busy: Boolean,
    context: Context,
    onSearch: (SearchChoice) -> Unit,
    onLlm: (LlmModel) -> Unit,
    onNoLlm: () -> Unit,
    onDecision: (DecisionChoice) -> Unit,
    onVoice: (VoiceChoice) -> Unit,
    onCancel: () -> Unit
) {
    item { Spacer(modifier = Modifier.height(16.dp)) }

    // 1. Search model
    item {
        SetupSection(
            title = stringResource(R.string.setup_search_title),
            description = stringResource(R.string.setup_search_desc),
            answered = ui.search != null
        )
    }
    item {
        val mb = (ui.searchBytes / 1_000_000).toInt()
        ChoiceCard(
            title = stringResource(R.string.setup_search_download, mb),
            description = null,
            selected = ui.search == SearchChoice.DOWNLOAD,
            installed = ui.searchInstalled,
            install = searchInstall,
            onSelect = {
                onSearch(SearchChoice.DOWNLOAD)
                // Re-tapping after a failure is the retry.
                if (!busy && !ui.searchInstalled && searchInstall is TtsInstallState.Failed) {
                    ModelDownloadService.downloadSearchModel(context)
                }
            },
            onCancel = onCancel
        )
    }
    item {
        ChoiceCard(
            title = stringResource(R.string.setup_search_skip),
            description = null,
            selected = ui.search == SearchChoice.SKIP,
            onSelect = { onSearch(SearchChoice.SKIP) }
        )
    }

    // 2. Language model
    item {
        SetupSection(
            title = stringResource(R.string.setup_llm_title),
            description = stringResource(R.string.setup_llm_desc),
            answered = ui.llmChoice != null
        )
    }
    items(ui.llmOptions.size) { index ->
        val option = ui.llmOptions[index]
        val install = llmInstall?.takeIf { it.first == option.model.id }?.second
        ChoiceCard(
            title = option.model.displayName +
                " · ${option.model.bytes / 1_000_000} MB" +
                if (option.recommended) " · " + stringResource(R.string.setup_recommended) else "",
            description = option.model.description,
            selected = ui.llmChoice == option.model.id,
            installed = option.installed,
            install = install,
            onSelect = {
                onLlm(option.model)
                if (!busy && !option.installed && install is TtsInstallState.Failed) {
                    ModelDownloadService.downloadModel(context, option.model)
                }
            },
            onCancel = onCancel
        )
    }
    item {
        ChoiceCard(
            title = stringResource(R.string.setup_llm_none),
            description = null,
            selected = ui.llmChoice == StartModel.LLM_NONE,
            onSelect = onNoLlm
        )
    }

    // 3. How the AI decides
    item {
        SetupSection(
            title = stringResource(R.string.setup_decision_title),
            description = stringResource(R.string.setup_decision_desc),
            answered = ui.decision != null
        )
    }
    item {
        ChoiceCard(
            title = stringResource(R.string.setup_decision_fast),
            description = stringResource(R.string.setup_decision_fast_desc),
            selected = ui.decision == DecisionChoice.FAST,
            onSelect = { onDecision(DecisionChoice.FAST) }
        )
    }
    item {
        ChoiceCard(
            title = stringResource(R.string.setup_decision_full),
            description = stringResource(R.string.setup_decision_full_desc),
            selected = ui.decision == DecisionChoice.FULL,
            onSelect = { onDecision(DecisionChoice.FULL) }
        )
    }

    // 4. Narration voice
    item {
        SetupSection(
            title = stringResource(R.string.setup_voice_title),
            description = stringResource(R.string.setup_voice_desc),
            answered = ui.voice != null
        )
    }
    item {
        ChoiceCard(
            title = stringResource(R.string.setup_voice_system),
            description = null,
            selected = ui.voice == VoiceChoice.SYSTEM,
            onSelect = { onVoice(VoiceChoice.SYSTEM) }
        )
    }
    item {
        ChoiceCard(
            title = stringResource(
                R.string.setup_voice_neural,
                ui.voiceName,
                (ui.voiceBytes / 1_000_000).toInt()
            ),
            description = null,
            selected = ui.voice == VoiceChoice.NEURAL,
            installed = ui.voiceInstalled,
            install = voiceInstall,
            onSelect = {
                onVoice(VoiceChoice.NEURAL)
                if (!busy && !ui.voiceInstalled && voiceInstall is TtsInstallState.Failed) {
                    ModelDownloadService.start(context, StartModel.RECOMMENDED_VOICE)
                }
            },
            onCancel = onCancel
        )
    }

    item { Spacer(modifier = Modifier.height(16.dp)) }
}

/** A question's title, its plain-words explanation and the "Choose one" nudge. */
@Composable
private fun SetupSection(
    title: String,
    description: String,
    answered: Boolean
) {
    Column {
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SettingsSubcategoryTitle(
                modifier = Modifier.weight(1f),
                title = title,
                color = MaterialTheme.colorScheme.secondary
            )
            if (!answered) {
                StyledText(
                    text = stringResource(R.string.setup_choose_one),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.padding(end = 18.dp)
                )
            }
        }
        StyledText(
            text = description,
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
        )
        Spacer(modifier = Modifier.height(4.dp))
    }
}

/**
 * One radio-style answer. When it stands for a download, the card also shows
 * its progress, and offers Cancel while the shared download slot is running.
 */
@Composable
private fun ChoiceCard(
    title: String,
    description: String?,
    selected: Boolean,
    onSelect: () -> Unit,
    installed: Boolean = false,
    install: TtsInstallState? = null,
    onCancel: () -> Unit = {}
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(8.dp))
                Column(Modifier.weight(1f)) {
                    StyledText(text = title, style = MaterialTheme.typography.titleSmall)
                    if (description != null) {
                        StyledText(
                            text = description,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                    if (installed) {
                        StyledText(
                            text = stringResource(R.string.ai_model_installed),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                }
                if (install is TtsInstallState.Downloading || install is TtsInstallState.Extracting) {
                    TextButton(onClick = onCancel) {
                        StyledText(stringResource(R.string.cancel))
                    }
                }
            }

            when (install) {
                is TtsInstallState.Downloading -> {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { install.fraction },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    StyledText(
                        text = "${install.bytesRead / 1_000_000} / " +
                            "${install.totalBytes / 1_000_000} MB",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }

                is TtsInstallState.Extracting -> {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    StyledText(
                        text = stringResource(id = R.string.tts_download_extracting),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }

                is TtsInstallState.Failed -> {
                    Spacer(Modifier.height(4.dp))
                    StyledText(
                        text = stringResource(id = R.string.tts_download_failed),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }

                else -> Unit
            }
        }
    }
}
