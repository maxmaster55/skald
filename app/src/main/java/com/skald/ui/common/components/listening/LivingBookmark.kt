/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.listening

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.ProgressBarRangeInfo

/**
 * Skald's cross-screen signature: a book-spine-like progress marker.
 * It is narrow enough to sit against cover art and exposes progress to TalkBack.
 */
@Composable
fun LivingBookmark(
    progress: Float,
    modifier: Modifier = Modifier
) {
    val value = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .width(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f) },
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(value)
                .background(MaterialTheme.colorScheme.tertiary)
        )
    }
}
