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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.skald.R
import com.skald.data.metadata.BookCandidate
import com.skald.presentation.book_info.BookInfoEvent
import com.skald.presentation.book_info.CandidateSearch
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.common.components.modal_bottom_sheet.ModalBottomSheet

/**
 * The covers the online sources found, for the reader to pick from.
 *
 * Matching a title across Open Library and AniList is reliable enough to decide
 * what to show first and not reliable enough to decide on its own — it once put
 * a theology cover on a web novel. Someone who owns the book recognises theirs
 * at a glance, so the ranking's job here is only to put the likely one on top.
 */
@Composable
fun BookInfoOnlineCoverBottomSheet(
    search: CandidateSearch,
    pickCover: (BookInfoEvent.OnPickOnlineCover) -> Unit,
    dismissBottomSheet: (BookInfoEvent.OnDismissBottomSheet) -> Unit
) {
    ModalBottomSheet(
        modifier = Modifier.fillMaxWidth(),
        onDismissRequest = { dismissBottomSheet(BookInfoEvent.OnDismissBottomSheet) },
        sheetGesturesEnabled = true
    ) {
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            item {
                StyledText(
                    text = stringResource(id = R.string.online_cover_title),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (search is CandidateSearch.Searching || search is CandidateSearch.Applying) {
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
            }

            val message = when (search) {
                CandidateSearch.NoResults -> R.string.online_cover_none
                is CandidateSearch.SearchFailed -> R.string.online_search_failed
                is CandidateSearch.ApplyFailed -> R.string.online_cover_fetch_failed
                else -> null
            }
            if (message != null) {
                item {
                    StyledText(
                        text = stringResource(id = message),
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 24.dp),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }

            val candidates = (search as? CandidateSearch.WithCandidates)?.candidates.orEmpty()
            items(candidates, key = { "${it.source}-${it.sourceId}" }) { candidate ->
                CandidateRow(
                    candidate = candidate,
                    onClick = { pickCover(BookInfoEvent.OnPickOnlineCover(candidate)) }
                )
            }

            item { Spacer(modifier = Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun CandidateRow(candidate: BookCandidate, onClick: () -> Unit) {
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
            // Author, year and source together: two editions of the same book
            // look identical by title alone, and the source is what explains why
            // a manga cover is sitting next to a paperback one.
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
        }
    }
}
