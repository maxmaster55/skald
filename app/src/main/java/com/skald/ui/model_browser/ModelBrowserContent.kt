/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.model_browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.models.HuggingFaceFile
import com.skald.data.models.HuggingFaceRepo
import com.skald.presentation.model_browser.ModelBrowserState
import com.skald.ui.common.components.common.SearchTextField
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
    onOpenRepo: (HuggingFaceRepo) -> Unit,
    onCloseRepo: () -> Unit,
    onAdd: (HuggingFaceFile) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { if (state.openRepo != null) onCloseRepo() else onBack() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.go_back_content_desc)
                        )
                    }
                },
                title = {
                    if (state.openRepo != null) {
                        StyledText(
                            text = state.openRepo.id,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1
                        )
                    } else {
                        SearchTextField(
                            modifier = Modifier.fillMaxWidth(),
                            initialQuery = "",
                            onQueryChange = onQueryChange,
                            onSearch = onSearch
                        )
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
            if (state.searching || state.loadingFiles) {
                item(key = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator(Modifier.size(28.dp)) }
                }
            }

            state.error?.let { error ->
                item(key = "error") {
                    StyledText(
                        text = error,
                        modifier = Modifier.padding(24.dp),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.error
                        )
                    )
                }
            }

            if (state.openRepo == null) {
                if (state.repos.isEmpty() && !state.searching) {
                    item(key = "hint") {
                        StyledText(
                            text = stringResource(
                                if (state.searched) R.string.model_browser_no_results
                                else R.string.model_browser_hint
                            ),
                            modifier = Modifier.padding(24.dp),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }

                items(state.repos, key = { it.id }) { repo ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenRepo(repo) }
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                    ) {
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
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    )
                }
            } else {
                if (state.files.isEmpty() && !state.loadingFiles) {
                    item(key = "no-files") {
                        StyledText(
                            text = stringResource(R.string.model_browser_no_files),
                            modifier = Modifier.padding(24.dp),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }

                items(state.files, key = { it.fileName }) { file ->
                    val alreadyAdded = state.added.any { it.url == file.downloadUrl }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            StyledText(
                                text = file.fileName.removeSuffix(".gguf"),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1
                            )
                            StyledText(
                                text = if (file.bytes > 0) "${file.bytes / 1_000_000} MB"
                                else stringResource(R.string.model_browser_unknown_size),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                        TextButton(
                            enabled = !alreadyAdded,
                            onClick = { onAdd(file) }
                        ) {
                            StyledText(
                                stringResource(
                                    if (alreadyAdded) R.string.model_browser_added
                                    else R.string.model_browser_add
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 1234567 -> "1.2M". Download counts on the Hub run to eight digits. */
private fun Long.compact(): String = when {
    this >= 1_000_000 -> "%.1fM".format(this / 1_000_000.0)
    this >= 1_000 -> "%.1fk".format(this / 1_000.0)
    else -> toString()
}
