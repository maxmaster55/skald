/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.chapters

import androidx.compose.runtime.Immutable

@Immutable
sealed class ChaptersEvent {
    data class OnSearch(val query: String) : ChaptersEvent()
    data object OnAnalyse : ChaptersEvent()
    data object OnResume : ChaptersEvent()
    data object OnCancelAnalysis : ChaptersEvent()
}
