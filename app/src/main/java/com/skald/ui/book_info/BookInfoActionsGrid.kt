/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.book_info

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.skald.ui.common.components.common.StyledText

/** One tile in the [BookInfoActionsGrid]. */
data class BookInfoAction(
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

/**
 * Every one-tap action the novel screen offers, in one place.
 *
 * These used to be scattered across the page as small text links and
 * paired rows the reader had to scroll past to find (Chapters/Search novel
 * mid-page, Move/Delete/metadata search after the whole description) — easy
 * to miss on first look and hard to relocate on the second. Laying them out
 * as one grid right under Listen/Read answers "what can I do with this book"
 * without a scroll.
 */
@Composable
fun BookInfoActionsGrid(actions: List<BookInfoAction>, columns: Int = 3) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        actions.chunked(columns).forEach { row ->
            // Height(Max) + fillMaxHeight on each tile: without it, a row
            // with one two-line label (its neighbours single-line) left the
            // shorter tiles squat against a visibly taller one instead of
            // reading as one even strip.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                row.forEachIndexed { index, action ->
                    BookInfoActionTile(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        shape = tileShape(index, row.size),
                        action = action
                    )
                }
                // An incomplete last row (e.g. 5 actions over 3 columns) keeps
                // its tiles the same width as a full row instead of stretching
                // to fill it.
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Rounds the two corners that face the row's outer edge; 4dp elsewhere so
 *  neighbouring tiles read as a group with a hairline gap, not one slab. */
private fun tileShape(indexInRow: Int, rowSize: Int): RoundedCornerShape {
    if (rowSize == 1) return RoundedCornerShape(16.dp)
    val start = if (indexInRow == 0) 16.dp else 4.dp
    val end = if (indexInRow == rowSize - 1) 16.dp else 4.dp
    return RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end)
}

@Composable
private fun BookInfoActionTile(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape,
    action: BookInfoAction
) {
    val content = if (action.enabled) MaterialTheme.colorScheme.onSurfaceVariant
    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)

    Column(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(enabled = action.enabled, onClick = action.onClick)
            .padding(vertical = 14.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        // Centered, not top-anchored: once the row is stretched to its
        // tallest tile, a one-line label should sit in the middle of that
        // extra height rather than floating at the top with dead space below.
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
    ) {
        Icon(
            imageVector = action.icon,
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(20.dp)
        )
        StyledText(
            text = action.label,
            style = MaterialTheme.typography.labelMedium.copy(
                color = content,
                textAlign = TextAlign.Center
            ),
            maxLines = 2
        )
    }
}
