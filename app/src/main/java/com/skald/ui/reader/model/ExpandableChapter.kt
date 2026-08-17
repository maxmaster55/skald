/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.reader.model

import androidx.compose.runtime.Immutable
import com.skald.domain.model.reader.ReaderText

@Immutable
data class ExpandableChapter(
    val parent: ReaderText.Chapter,
    val expanded: Boolean,
    val chapters: List<ReaderText.Chapter>?
)