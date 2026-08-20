/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.book_info

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoveUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.presentation.book_info.BookInfoEvent

@Composable
fun BookInfoLayoutActions(
    showMoveDialog: (BookInfoEvent.OnShowMoveDialog) -> Unit,
    showDeleteDialog: (BookInfoEvent.OnShowDeleteDialog) -> Unit,
    // Book metadata search (manual, on-demand)
    showMetadataSearchBottomSheet: (BookInfoEvent.OnShowMetadataSearchBottomSheet) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .clip(MaterialTheme.shapes.large),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            BookInfoLayoutActionsItem(
                modifier = Modifier.weight(1f),
                alignmentStart = true,
                title = stringResource(id = R.string.move),
                icon = Icons.Default.MoveUp,
                onClick = {
                    showMoveDialog(BookInfoEvent.OnShowMoveDialog)
                }
            )

            BookInfoLayoutActionsItem(
                modifier = Modifier.weight(1f),
                alignmentStart = false,
                title = stringResource(id = R.string.delete),
                icon = Icons.Default.Delete,
                onClick = {
                    showDeleteDialog(BookInfoEvent.OnShowDeleteDialog)
                }
            )
        }

        Spacer(Modifier.height(2.dp))

        // No neighbour to pair against, unlike Move/Delete above — standalone
        // so it gets fully rounded corners instead of the half-square edge
        // built for a two-item row.
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .clip(MaterialTheme.shapes.large)
        ) {
            BookInfoLayoutActionsItem(
                modifier = Modifier.fillMaxWidth(),
                alignmentStart = true,
                standalone = true,
                title = stringResource(id = R.string.search_metadata_title),
                icon = Icons.Default.Search,
                onClick = {
                    showMetadataSearchBottomSheet(BookInfoEvent.OnShowMetadataSearchBottomSheet)
                }
            )
        }
    }
}