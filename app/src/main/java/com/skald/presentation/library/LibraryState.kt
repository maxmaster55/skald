/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.library

import androidx.compose.runtime.Immutable
import com.skald.core.BottomSheet
import com.skald.core.Dialog
import com.skald.domain.model.history.History
import com.skald.domain.network.NetworkStatus
import com.skald.presentation.library.model.SelectableBook

@Immutable
data class LibraryState(
    val books: List<SelectableBook> = emptyList(),

    /** Most recent history entry, powering the resume companion card. */
    val resume: History? = null,

    /** Downloaded chapter count per book id; only books with content on disk. */
    val offlineCounts: Map<Int, Int> = emptyMap(),

    /** The book list's load lifecycle; the only source of loading/empty/error. */
    val phase: LibraryPhase = LibraryPhase.Loading,

    /** Connectivity, from the network callback; with [phase] it forms [home]. */
    val network: NetworkStatus = NetworkStatus.Online,

    val selectedItemsCount: Int = 0,
    val hasSelectedItems: Boolean = false,

    val showSearch: Boolean = false,
    val searchQuery: String = "",
    val hasFocused: Boolean = false,

    val dialog: Dialog? = null,
    val bottomSheet: BottomSheet? = null
) {
    val home: LibraryHome get() = LibraryHome(phase, network)
}
