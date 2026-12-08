/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.skald.ui.design.SkeletonBlock
import com.skald.ui.theme.SkaldTokens

@Composable
fun ReaderLoadingPlaceholder() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = SkaldTokens.space8, vertical = SkaldTokens.space8),
        verticalArrangement = Arrangement.spacedBy(SkaldTokens.space3)
    ) {
        SkeletonBlock(height = 22.dp)
        SkeletonBlock(height = 16.dp)
        SkeletonBlock(height = 16.dp)
        SkeletonBlock(height = 16.dp)
        SkeletonBlock(height = 16.dp)
        SkeletonBlock(height = 16.dp)
        SkeletonBlock(height = 16.dp)
    }
}
