/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.model.library

import androidx.compose.runtime.Immutable
import com.skald.presentation.library.model.LibrarySortOrder

@Immutable
data class Category(
    val id: Int = 0,
    val title: String,
    val order: Int = 0,
    val sortOrder: LibrarySortOrder = LibrarySortOrder.LAST_READ,
    val sortOrderDescending: Boolean = true
)