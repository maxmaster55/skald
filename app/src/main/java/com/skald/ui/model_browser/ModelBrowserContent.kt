/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.model_browser

import com.skald.presentation.model_browser.RepoFiles
import com.skald.presentation.model_browser.RepoSearch
import com.skald.presentation.model_browser.repo
import com.skald.ui.common.components.search.SkaldSearchField
import com.skald.ui.states.ModelSearchEmpty
import com.skald.ui.states.ModelSearchError
import com.skald.ui.states.ModelSearchLoading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.embeddings.Accelerator
import com.skald.data.models.ModelKind
import com.skald.data.models.HuggingFaceFile
import com.skald.data.models.RecommendationTier
import com.skald.data.models.HuggingFaceRepo
import com.skald.data.models.HuggingFaceSuggestion
import com.skald.presentation.model_browser.ModelBrowserState
import com.skald.ui.common.components.common.StyledText

/**
 * Two levels: repositories matching a search, then the GGUF files inside one.
 *
 * Files rather than repositories are the thing worth choosing — a single repo
 * routinely carries Q3 through Q8 of the same model, and the quantisation is
 * exactly the size/quality trade-off a phone user is picking between.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelBrowserContent(
    state: ModelBrowserState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onToggleTag: (Accelerator) -> Unit,
    onToggleKind: (ModelKind) -> Unit,
    onOpenRepo: (HuggingFaceRepo) -> Unit,
    onCloseRepo: () -> Unit,
    onAddOrDownload: (HuggingFaceFile) -> Unit,
    onCancelDownload: () -> Unit,
    onBack: () -> Unit
) {
    val openRepo = state.repoFiles.repo
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { if (openRepo != null) onCloseRepo() else onBack() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.go_back_content_desc)
                        )
                    }
                },
                title = {
                    if (openRepo != null) {
                        StyledText(
                            text = openRepo.id,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1
                        )
                    } else {
                        Column {
                            StyledText(
                                text = stringResource(R.string.model_browser_title),
                                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                            )
                            StyledText(
                                text = stringResource(R.string.model_browser_subtitle),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // Above the results rather than in the toolbar: the tags change what a
            // search returns, so they belong where the results are, not tucked
            // behind the field that only holds the words.
            if (openRepo == null) {
                item(key = "search") {
                    SkaldSearchField(
                        query = state.query,
                        onQueryChange = onQueryChange,
                        onSearch = onSearch,
                        hint = stringResource(R.string.model_browser_hint),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
                item(key = "job-tags") {
                    JobTags(selected = state.kinds, onToggle = onToggleKind)
                }
                item(key = "hardware-tags") {
                    HardwareTags(selected = state.tags, onToggle = onToggleTag)
                }
            }

            if (state.downloadError != null) {
                item(key = "download-error") {
                    DownloadErrorBanner(state.downloadError!!)
                }
            }

            if (openRepo == null) {
                // The curated handful stays on top of an untouched page: they are
                // the ones verified to load in this app, which is not something
                // the Hub's download count can tell you.
                if (state.query.isBlank()) {
                    item(key = "suggested-title") {
                        SuggestedHeader()
                    }
                    items(
                        state.suggestions,
                        key = { "${it.repoId}/${it.fileName}" }
                    ) { suggestion ->
                        val modelId = suggestion.file.modelId()
                        SuggestionCard(
                            suggestion = suggestion,
                            downloading = state.downloading?.modelId == modelId,
                            downloadFraction = state.downloading?.fraction
                                ?.takeIf { state.downloading?.modelId == modelId },
                            installed = modelId in state.installedIds,
                            active = state.activeModelId == modelId,
                            added = state.added.any { it.id == modelId },
                            busy = state.downloading != null,
                            onAdd = { onAddOrDownload(suggestion.file) },
                            onCancel = onCancelDownload
                        )
                    }
                    item(key = "ranked-title") {
                        SectionHeader(stringResource(R.string.model_browser_most_downloaded))
                    }
                }

                when (val search = state.search) {
                    RepoSearch.Idle -> if (state.query.isBlank() && state.suggestions.isEmpty()) {
                        item(key = "empty") { EmptyHint(stringResource(R.string.model_browser_hint)) }
                    }
                    RepoSearch.Searching -> item(key = "loading") { ModelSearchLoading() }
                    RepoSearch.Empty -> item(key = "empty") { ModelSearchEmpty() }
                    is RepoSearch.Failed -> item(key = "error") { ModelSearchError(search.message, onRetry = onSearch) }
                    is RepoSearch.Results -> Unit
                }

                itemsIndexed((state.search as? RepoSearch.Results)?.repos.orEmpty(), key = { _, repo -> repo.id }) { index, repo ->
                    RepoRow(repo = repo, rank = index + 1, onOpenRepo = onOpenRepo)
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                }
            } else {
                when (val files = state.repoFiles) {
                    is RepoFiles.Loading -> item(key = "loading") { ModelSearchLoading() }
                    is RepoFiles.Failed -> item(key = "error") {
                        ModelSearchError(files.message, onRetry = { onOpenRepo(files.repo) })
                    }
                    is RepoFiles.Listed -> if (files.files.isEmpty()) {
                        item(key = "no-files") { EmptyHint(stringResource(R.string.model_browser_no_files)) }
                    }
                    RepoFiles.Closed -> Unit
                }

                items((state.repoFiles as? RepoFiles.Listed)?.files.orEmpty(), key = { it.fileName }) { file ->
                    FileRow(
                        file = file,
                        recommendation = state.fileRecommendations[file.fileName] ?: RecommendationTier.COMPATIBLE,
                        downloading = state.downloading?.modelId == file.modelId(),
                        downloadFraction = state.downloading?.fraction
                            ?.takeIf { state.downloading?.modelId == file.modelId() },
                        installed = file.modelId() in state.installedIds,
                        active = state.activeModelId == file.modelId(),
                        added = state.added.any { it.id == file.modelId() },
                        busy = state.downloading != null,
                        onAdd = { onAddOrDownload(file) },
                        onCancel = onCancelDownload
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    StyledText(
        text = text,
        modifier = Modifier.padding(24.dp),
        style = MaterialTheme.typography.bodyMedium.copy(
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    )
}

@Composable
private fun DownloadErrorBanner(error: String) {
    StyledText(
        text = stringResource(R.string.model_browser_download_failed, error),
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium.copy(
            color = MaterialTheme.colorScheme.error
        )
    )
}

@Composable
private fun SuggestedHeader() {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp)) {
        StyledText(
            text = stringResource(R.string.model_browser_suggested_title),
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.height(2.dp))
        StyledText(
            text = stringResource(R.string.model_browser_suggested_hint),
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }
}

@Composable
private fun SuggestionCard(
    suggestion: HuggingFaceSuggestion,
    downloading: Boolean,
    downloadFraction: Float?,
    installed: Boolean,
    active: Boolean,
    added: Boolean,
    busy: Boolean,
    onAdd: () -> Unit,
    onCancel: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (suggestion.recommended) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StyledText(
                            text = suggestion.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1
                        )
                        if (suggestion.recommended) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Outlined.Star,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    StyledText(
                        text = stringResource(
                            R.string.model_browser_quant_size,
                            suggestion.file.quant?.uppercase() ?: "",
                            formatBytes(suggestion.bytes)
                        ),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
                if (suggestion.recommended) {
                    Spacer(Modifier.width(8.dp))
                    StyledText(
                        text = stringResource(R.string.model_browser_recommended),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            StyledText(
                text = stringResource(suggestion.whyRes),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            Spacer(Modifier.height(8.dp))

            TrailingAction(
                downloading = downloading,
                installed = installed,
                active = active,
                added = added,
                busy = busy,
                onAdd = onAdd,
                onCancel = onCancel
            )
            if (downloading) {
                Spacer(Modifier.height(8.dp))
                DownloadProgress(fraction = downloadFraction ?: 0f, onCancel = onCancel)
            }
        }
    }
}

@Composable
private fun RepoRow(repo: HuggingFaceRepo, rank: Int, onOpenRepo: (HuggingFaceRepo) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onOpenRepo(repo) }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The position in the list, which is the ranking — downloads are already
        // spelled out below, so this only has to say "where in the order".
        StyledText(
            text = "$rank",
            modifier = Modifier.width(32.dp),
            style = MaterialTheme.typography.titleMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            maxLines = 1
        )
        Column(Modifier.weight(1f)) {
            StyledText(
                text = repo.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            StyledText(
                text = "${repo.owner} · ${repo.downloads.compact()} downloads",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 1
            )
        }
    }
}

/** A plain list heading, matching the one the suggestions block already uses. */
@Composable
private fun SectionHeader(text: String) {
    StyledText(
        text = text,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleSmall.copy(
            color = MaterialTheme.colorScheme.primary
        )
    )
}

@Composable
private fun RecommendationBadge(recommendation: RecommendationTier) {
    val (backgroundColor, textColor, text) = when (recommendation) {
        RecommendationTier.RECOMMENDED -> Triple(
            MaterialTheme.colorScheme.tertiary,
            MaterialTheme.colorScheme.onTertiary,
            R.string.model_browser_recommended_for_device
        )
        RecommendationTier.SLOW -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            R.string.model_browser_may_be_slow
        )
        RecommendationTier.TOO_LARGE -> Triple(
            MaterialTheme.colorScheme.error.copy(alpha = 0.8f),
            MaterialTheme.colorScheme.onError,
            R.string.model_browser_too_large
        )
        else -> return
    }
    
    Surface(
        modifier = Modifier
            .padding(2.dp)
            .height(20.dp),
        shape = MaterialTheme.shapes.small,
        color = backgroundColor,
        contentColor = textColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StyledText(
                text = stringResource(text),
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun FileRow(
    file: HuggingFaceFile,
    recommendation: RecommendationTier,
    downloading: Boolean,
    downloadFraction: Float?,
    installed: Boolean,
    active: Boolean,
    added: Boolean,
    busy: Boolean,
    onAdd: () -> Unit,
    onCancel: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StyledText(
                        text = file.fileName.removeSuffix(".gguf"),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    if (recommendation != RecommendationTier.COMPATIBLE) {
                        Spacer(Modifier.width(8.dp))
                        RecommendationBadge(recommendation = recommendation)
                    }
                }
                StyledText(
                    text = stringResource(
                        R.string.model_browser_quant_size,
                        file.quant?.uppercase() ?: "",
                        if (file.bytes > 0) formatBytes(file.bytes)
                        else stringResource(R.string.model_browser_unknown_size)
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
            Spacer(Modifier.width(12.dp))
            TrailingAction(
                downloading = downloading,
                installed = installed,
                active = active,
                added = added,
                busy = busy,
                onAdd = onAdd,
                onCancel = onCancel
            )
        }
        if (downloading) {
            Spacer(Modifier.height(6.dp))
            DownloadProgress(fraction = downloadFraction ?: 0f, onCancel = onCancel)
        }
    }
}

/**
 * The compact control on the right of a model row: a cancel button while it is
 * downloading, an installed badge once it is on disk, otherwise Add/Download.
 */
@Composable
private fun TrailingAction(
    downloading: Boolean,
    installed: Boolean,
    active: Boolean,
    added: Boolean,
    busy: Boolean,
    onAdd: () -> Unit,
    onCancel: () -> Unit
) {
    when {
        downloading -> {
            TextButton(onClick = onCancel) {
                StyledText(stringResource(R.string.model_browser_cancel))
            }
        }

        installed -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (active) {
                    StyledText(
                        text = stringResource(R.string.model_browser_active),
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = MaterialTheme.colorScheme.primary
                        )
                    )
                }
                StyledText(
                    text = stringResource(R.string.model_browser_installed),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }

        else -> {
            TextButton(
                enabled = !busy,
                onClick = onAdd
            ) {
                StyledText(
                    stringResource(
                        if (added) R.string.model_browser_download
                        else R.string.model_browser_add
                    )
                )
            }
        }
    }
}

/** A full-width progress line: determinate bar plus percent and cancel. */
@Composable
private fun DownloadProgress(fraction: Float, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            progress = { fraction.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StyledText(
                text = stringResource(
                    R.string.model_browser_download_percent,
                    (fraction * 100).toInt()
                ),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            TextButton(onClick = onCancel) {
                StyledText(stringResource(R.string.model_browser_cancel))
            }
        }
    }
}

/** "hf:repo/file" — the id [com.skald.data.models.LlmModel] uses for this file. */
private fun HuggingFaceFile.modelId(): String = "hf:$repoId:$fileName"

/** 123456789 -> "123 MB", 1234567890 -> "1.2 GB". */
private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000 -> "%.0f MB".format(bytes / 1_000_000.0)
    else -> "%.0f KB".format(bytes / 1_000.0)
}

/** 1234567 -> "1.2M". Download counts on the Hub run to eight digits. */
private fun Long.compact(): String = when {
    this >= 1_000_000 -> "%.1fM".format(this / 1_000_000.0)
    this >= 1_000 -> "%.1fk".format(this / 1_000.0)
    else -> toString()
}

/**
 * Narrows the search to the job a model is for.
 *
 * "Questions" and "Search" rather than "generation" and "embedding": the screen
 * everywhere else names models by the job they do, and a reader looking for a
 * search model should not have to know the word for it.
 */
@Composable
private fun JobTags(
    selected: Set<ModelKind>,
    onToggle: (ModelKind) -> Unit
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StyledText(
            text = stringResource(R.string.model_browser_filter_job),
            style = MaterialTheme.typography.labelMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
        ModelKind.entries.forEach { kind ->
            FilterChip(
                selected = kind in selected,
                onClick = { onToggle(kind) },
                label = {
                    StyledText(
                        text = stringResource(
                            when (kind) {
                                ModelKind.GENERATION -> R.string.ai_job_questions
                                ModelKind.EMBEDDING -> R.string.ai_job_search
                            }
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            )
        }
    }
}

/**
 * Narrows the search to models that can run on the chosen hardware.
 *
 * Nothing is selected by default, and that means every format rather than none:
 * a filter the user never touched should not be silently hiding most of the Hub
 * from them.
 */
@Composable
private fun HardwareTags(
    selected: Set<Accelerator>,
    onToggle: (Accelerator) -> Unit
) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StyledText(
            text = stringResource(R.string.model_browser_filter_hint),
            style = MaterialTheme.typography.labelMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
        Accelerator.entries.forEach { tag ->
            FilterChip(
                selected = tag in selected,
                onClick = { onToggle(tag) },
                label = {
                    StyledText(
                        text = stringResource(
                            when (tag) {
                                Accelerator.CPU -> R.string.model_can_use_cpu
                                Accelerator.GPU -> R.string.model_can_use_gpu
                                Accelerator.NPU -> R.string.model_can_use_npu
                            }
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            )
        }
    }
}
