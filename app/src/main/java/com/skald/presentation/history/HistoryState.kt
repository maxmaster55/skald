/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.history

import com.skald.presentation.core.LoadPhase
import androidx.compose.runtime.Immutable
import com.skald.core.Dialog
import com.skald.presentation.history.model.GroupedHistory

@Immutable
data class HistoryState(
    val history: List<GroupedHistory> = emptyList(),

    val isRefreshing: Boolean = false,
    /** Where the history load is; see [com.skald.presentation.core.LoadMachine]. */
    val phase: LoadPhase = LoadPhase.Loading,

    val showSearch: Boolean = false,
    val searchQuery: String = "",
    val hasFocused: Boolean = false,

    val dialog: Dialog? = null
)