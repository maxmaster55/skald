/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.novel_search

import androidx.compose.runtime.Immutable
import com.skald.domain.model.analysis.SearchFilter

@Immutable
sealed class NovelSearchEvent {
    data class OnQueryChange(val query: String) : NovelSearchEvent()
    data class OnFilterChange(val filter: SearchFilter) : NovelSearchEvent()
    data object OnAsk : NovelSearchEvent()
    data object OnDismissAnswer : NovelSearchEvent()
    data object OnDownloadSemanticModel : NovelSearchEvent()
}
