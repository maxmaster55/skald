/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.dto

import androidx.room.Embedded

/** A book row plus the time of its latest history entry; null when it was never opened. */
data class BookWithLastOpened(
    @Embedded val book: BookEntity,
    val lastOpened: Long?
)
