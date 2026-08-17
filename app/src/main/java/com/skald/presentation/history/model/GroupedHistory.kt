/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.history.model

import androidx.compose.runtime.Immutable
import com.skald.domain.model.history.History

@Immutable
data class GroupedHistory(
    val title: String,
    val history: List<History>
)