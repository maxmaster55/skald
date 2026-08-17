/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.model.history

import androidx.compose.runtime.Immutable
import com.skald.domain.model.library.Book

@Immutable
data class History(
    val id: Int,
    val book: Book,
    val time: Long
)