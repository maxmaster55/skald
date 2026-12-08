/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("FunctionName")

package com.skald.ui.settings.library

import androidx.compose.foundation.lazy.LazyListScope
import com.skald.ui.settings.library.backup.LibraryBackupSubcategory
import com.skald.ui.settings.library.categories.LibraryCategoriesSubcategory
import com.skald.ui.settings.library.display.LibraryDisplaySubcategory
import com.skald.ui.settings.library.sort.LibrarySortSubcategory
import com.skald.ui.settings.library.tabs.LibraryTabsSubcategory

fun LazyListScope.LibrarySettingsCategory() {
    LibraryCategoriesSubcategory()
    LibraryDisplaySubcategory()
    LibraryTabsSubcategory()
    LibrarySortSubcategory()
    LibraryBackupSubcategory(
        showDivider = false
    )
}