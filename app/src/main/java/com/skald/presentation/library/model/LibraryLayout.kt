/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.library.model

import androidx.annotation.StringRes
import com.skald.R

enum class LibraryLayout(@StringRes val title: Int) {
    GRID(R.string.layout_grid),
    LIST(R.string.layout_list)
}