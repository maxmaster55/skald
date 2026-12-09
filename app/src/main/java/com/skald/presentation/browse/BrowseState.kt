/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.browse

import androidx.compose.runtime.Immutable
import com.skald.core.BottomSheet
import com.skald.core.Dialog
import com.skald.presentation.core.LoadPhase
import com.skald.presentation.browse.model.SelectableFile
import com.skald.presentation.browse.model.SelectableNullableBook

@Immutable
data class BrowseState(
    val files: List<SelectableFile> = emptyList(),

    /** Where the folder scan is; see [com.skald.presentation.core.LoadMachine]. Empty is Ready with no files. */
    val phase: LoadPhase = LoadPhase.Loading,
    val isRefreshing: Boolean = false,

    val selectedItemsCount: Int = 0,
    val hasSelectedItems: Boolean = false,

    val showSearch: Boolean = false,
    val searchQuery: String = "",
    val hasFocused: Boolean = false,

    val dialog: Dialog? = null,
    val bottomSheet: BottomSheet? = null,

    val selectedBooksAddDialog: List<SelectableNullableBook> = emptyList(),
    val loadingAddDialog: Boolean = false
)