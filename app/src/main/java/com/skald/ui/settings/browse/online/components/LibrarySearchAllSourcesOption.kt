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
fun LibrarySearchAllSourcesOption() {
    val settings = LocalSettings.current

    // Pointless on its own: without online results in the shelf search there is
    // no sweep for this to widen, so it appears only once that is on.
    if (!settings.librarySearchOnline.value) return

    SwitchWithTitle(
        selected = settings.librarySearchAllSources.value,
        title = stringResource(R.string.settings_library_search_all),
        description = stringResource(R.string.settings_library_search_all_desc),
        onClick = {
            settings.librarySearchAllSources.update(!settings.librarySearchAllSources.lastValue)
        }
    )
}
