/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

@file:Suppress("FunctionName")

package com.skald.ui.settings.browse

import androidx.compose.foundation.lazy.LazyListScope
import com.skald.ui.settings.browse.display.BrowseDisplaySubcategory
import com.skald.ui.settings.browse.online.BrowseOnlineSubcategory
import com.skald.ui.settings.browse.scan.BrowseScanSubcategory

fun LazyListScope.BrowseSettingsCategory() {
    BrowseScanSubcategory()
    BrowseOnlineSubcategory()
    BrowseDisplaySubcategory(
        showDivider = false
    )
}