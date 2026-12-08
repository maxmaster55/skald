/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.book_info

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.skald.R
import com.skald.data.metadata.BookCandidate
import com.skald.domain.model.library.Book
import com.skald.presentation.book_info.BookInfoEvent
import com.skald.presentation.book_info.CandidateSearch
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.components.modal_bottom_sheet.ModalBottomSheet

/**
 * Manual, on-demand book metadata search.
 *
 * The automatic background enrichment (MetadataStage) never overwrites a user's
 * own edits. This screen is different — the user explicitly searches and picks,
 * so tapping a result REPLACES the current title, author, cover and description.
 * The UI makes this unambiguous: the button says "Apply" and the sheet header
 * says "Search for cover & info".
 */
@Composable
fun BookInfoMetadataSearchBottomSheet(
    book: Book,
    queryTitle: String,
    queryAuthor: String,
    search: CandidateSearch,
    searchMetadata: (BookInfoEvent.OnSearchMetadata) -> Unit,
    applyCandidate: (BookInfoEvent.OnApplyMetadataCandidate) -> Unit,
    dismiss: (BookInfoEvent.OnDismissMetadataSearchBottomSheet) -> Unit
) {
    val busy = search is CandidateSearch.Searching || search is CandidateSearch.Applying
    var titleText by remember { mutableStateOf(queryTitle) }
    var authorText by remember { mutableStateOf(queryAuthor) }

    ModalBottomSheet(
        modifier = Modifier.fillMaxWidth(),
        onDismissRequest = { dismiss(BookInfoEvent.OnDismissMetadataSearchBottomSheet) },
        sheetGesturesEnabled = true
    ) {
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            // Header
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    StyledText(
                        text = stringResource(id = R.string.search_metadata_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    StyledText(
                        text = stringResource(id = R.string.apply_replaces),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }

            // Search fields
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                ) {
                    TextField(
                        value = titleText,
                        onValueChange = { titleText = it },
                        label = { StyledText(text = stringResource(R.string.title)) },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions.Default
                    )
                    Spacer(Modifier.height(12.dp))
                    TextField(
                        value = authorText,
                        onValueChange = { authorText = it },
                        label = { StyledText(text = stringResource(R.string.author)) },
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions.Default
                    )
                }
            }

            // Search button
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    FilledTonalButton(
                        onClick = { searchMetadata(BookInfoEvent.OnSearchMetadata(titleText, authorText)) },
                        enabled = !busy && (titleText.isNotBlank() || authorText.isNotBlank())
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            stringResource(
                                when (search) {
                                    CandidateSearch.Searching -> R.string.searching
                                    is CandidateSearch.Applying -> R.string.applying_metadata
                                    else -> R.string.search_metadata
                                }
                            )
                        )
                    }
                }
            }

            // Results
            if (busy) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
            } else if (search is CandidateSearch.NoResults || search is CandidateSearch.SearchFailed) {
                item {
                    StyledText(
                        text = stringResource(
                            id = if (search is CandidateSearch.SearchFailed) {
                                R.string.online_search_failed
                            } else {
                                R.string.online_cover_none
                            }
                        ),
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 24.dp),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            } else if (search is CandidateSearch.WithCandidates) {
                if (search is CandidateSearch.ApplyFailed) {
                    item {
                        StyledText(
                            text = stringResource(id = R.string.metadata_cover_fetch_failed),
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.error
                            )
                        )
                    }
                }
                items(search.candidates, key = { "${it.source}-${it.sourceId}" }) { candidate ->
                    MetadataCandidateRow(
                        candidate = candidate,
                        onClick = { applyCandidate(BookInfoEvent.OnApplyMetadataCandidate(candidate)) }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun MetadataCandidateRow(candidate: BookCandidate, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            modifier = Modifier.size(width = 52.dp, height = 74.dp),
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            AsyncImage(
                model = candidate.coverUrl,
                contentDescription = candidate.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.Center) {
            StyledText(
                text = candidate.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2
            )
            StyledText(
                text = listOfNotNull(
                    candidate.author.ifBlank { null },
                    candidate.firstPublishYear?.toString(),
                    candidate.source.name.lowercase().replace('_', ' ')
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 1
            )
            // Show if there's a description/blurb available
            
        }
    }
}