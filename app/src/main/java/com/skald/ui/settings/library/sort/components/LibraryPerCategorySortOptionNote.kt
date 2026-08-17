/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.library.sort.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.settings.components.SettingsSubcategoryNote

@Composable
fun LibraryPerCategorySortOptionNote() {
    SettingsSubcategoryNote(
        text = stringResource(id = R.string.library_per_category_sort_option_note)
    )
}