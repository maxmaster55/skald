/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.reader.model

import androidx.annotation.StringRes
import com.skald.R


enum class ReaderProgressCount(@StringRes val title: Int) {
    PERCENTAGE(R.string.progress_count_percentage),
    QUANTITY(R.string.progress_count_quantity)
}