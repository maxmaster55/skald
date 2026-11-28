/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.online

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.data.source.HtmlSource
import com.skald.data.source.OnlineSource
import com.skald.data.source.SourceCatalog
import com.skald.ui.common.components.common.StyledText

/**
 * Pick the catalog the online screen browses.
 *
 * A searchable sheet rather than a chip row: the catalog list is in the
 * hundreds, so the only thing that scales is typing the site's name.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcePickerSheet(
    selectedId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    /** Catalogs searched together; null hides the pin affordance entirely. */
    pinned: Set<String>? = null,
    onPinToggle: ((String) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val sources = remember(query) { SourceCatalog.all.matching(query) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxHeight(0.85f)) {
            StyledText(
                text = stringResource(R.string.source_picker_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            StyledText(
                text = if (!pinned.isNullOrEmpty()) {
                    stringResource(R.string.source_picker_pinned_count, pinned.size)
                } else {
                    stringResource(R.string.source_picker_count, SourceCatalog.all.size)
                },
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.padding(horizontal = 24.dp)
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = { StyledText(stringResource(R.string.source_picker_search)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            )
            if (sources.isEmpty()) {
                // Searching 144 catalogs and matching none should say so, not
                // leave the sheet looking like it failed to load.
                StyledText(
                    text = stringResource(R.string.source_picker_no_matches),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 24.dp)
                )
            }
            LazyColumn(Modifier.fillMaxWidth()) {
                items(sources, key = { it.id }) { source ->
                    SourceRow(
                        source = source,
                        selected = source.id == selectedId,
                        pinned = pinned?.contains(source.id),
                        onPinToggle = onPinToggle?.let { toggle -> { toggle(source.id) } },
                        onClick = {
                            onSelect(source.id)
                            onDismiss()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceRow(
    source: OnlineSource,
    selected: Boolean,
    onClick: () -> Unit,
    pinned: Boolean? = null,
    onPinToggle: (() -> Unit)? = null
) {
    val widgets: com.skald.presentation.plugins.PluginWidgetsModel =
        androidx.hilt.navigation.compose.hiltViewModel()
    val status by remember(source.id) { widgets.sourceHealth(source.id) }
        .collectAsStateWithLifecycle(initialValue = null)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            StyledText(text = source.name, style = MaterialTheme.typography.bodyLarge)
            source.language()?.let { language ->
                StyledText(
                    text = language,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }            // Plugin-served catalogs say whether they currently load.
            status?.let { com.skald.ui.plugins.SourceStatusMark(it) }
        }
        // Pinning is independent of selection: the radio picks the catalog the
        // screen opens with, the pin adds it to what a search covers.
        if (onPinToggle != null) {
            IconButton(onClick = onPinToggle) {
                Icon(
                    imageVector = if (pinned == true) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = stringResource(
                        if (pinned == true) R.string.source_picker_unpin
                        else R.string.source_picker_pin
                    ),
                    tint = if (pinned == true) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

/** Display name of a source's language, for the sites that declare one. */
fun OnlineSource.language(): String? = (this as? HtmlSource)?.siteLanguage

private fun List<OnlineSource>.matching(query: String): List<OnlineSource> {
    val needle = query.trim()
    if (needle.isEmpty()) return this
    return filter {
        it.name.contains(needle, ignoreCase = true) || it.id.contains(needle, ignoreCase = true)
    }
}
