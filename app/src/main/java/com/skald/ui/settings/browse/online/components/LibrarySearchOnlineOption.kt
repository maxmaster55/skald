/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings.browse.online.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.skald.R
import com.skald.ui.common.components.settings.SwitchWithTitle
import com.skald.ui.common.helpers.LocalSettings

@Composable
fun LibrarySearchOnlineOption() {
    val settings = LocalSettings.current

    SwitchWithTitle(
        selected = settings.librarySearchOnline.value,
        title = stringResource(R.string.settings_library_search_online),
        description = stringResource(R.string.settings_library_search_online_desc),
        onClick = {
            settings.librarySearchOnline.update(!settings.librarySearchOnline.lastValue)
        }
    )
}
