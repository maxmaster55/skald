/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.reader.model

import androidx.annotation.StringRes
import com.skald.R

/** How reader content is laid out and navigated. */
enum class ReaderReadingMode(@StringRes val title: Int) {
    /** Existing behavior: one continuously scrollable column. */
    CONTINUOUS(R.string.reading_mode_continuous),

    /** Content is split into chapter-sized pages, swiped left/right with a slide transition. */
    PAGINATED(R.string.reading_mode_paginated)
}
