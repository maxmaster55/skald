/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.DisplaySettings
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Public
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.skald.ui.common.components.settings_row.SettingsGroup
import com.skald.ui.common.components.settings_row.SettingsRow
import com.skald.ui.common.components.settings_row.rowPosition
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.R
import com.skald.ui.common.components.common.LazyColumnWithScrollbar
import com.skald.ui.online.SourcePickerSheet
import com.skald.ui.common.helpers.LocalSettings
import com.skald.data.source.PinnedSources
import com.skald.data.source.SourceCatalog
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue

@Composable
fun SettingsLayout(
    listState: LazyListState,
    paddingValues: PaddingValues,
    navigateToGeneralSettings: () -> Unit,
    navigateToMascotSettings: () -> Unit,
    navigateToAppearanceSettings: () -> Unit,
    navigateToReaderSettings: () -> Unit,
    navigateToAiVoiceSettings: () -> Unit,
    navigateToLibrarySettings: () -> Unit,
    navigateToBrowseSettings: () -> Unit,
    navigateToAbout: () -> Unit
) {
    val settings = LocalSettings.current
    var showSourcePicker by remember { mutableStateOf(false) }

    val pinnedSources = PinnedSources.decode(settings.pinnedSources.value)
    if (showSourcePicker) {
        SourcePickerSheet(
            selectedId = settings.onlineSource.value,
            onSelect = { settings.onlineSource.update(it) },
            onDismiss = { showSourcePicker = false },
            pinned = pinnedSources,
            onPinToggle = { id ->
                settings.pinnedSources.update(
                    PinnedSources.encode(PinnedSources.toggle(pinnedSources, id))
                )
            }
        )
    }

    val onlineSourceName = (SourceCatalog.byId[settings.onlineSource.value]
        ?: SourceCatalog.all.firstOrNull())?.name
        ?: stringResource(id = R.string.online_settings_desc)
    // Grouped by what the reader is doing: reading, how it looks, where books
    // come from, and the app itself.
    val groups = listOf(
        R.string.settings_group_reading to listOf(
            Entry(Icons.Outlined.LocalLibrary, R.string.reader_settings, stringResource(R.string.reader_settings_desc), navigateToReaderSettings),
            Entry(Icons.Outlined.AutoAwesome, R.string.ai_voice_settings, stringResource(R.string.ai_voice_settings_desc), navigateToAiVoiceSettings)
        ),
        R.string.settings_group_look to listOf(
            Entry(Icons.Outlined.Palette, R.string.appearance_settings, stringResource(R.string.appearance_settings_desc), navigateToAppearanceSettings),
            Entry(Icons.Outlined.Face, R.string.mascot_settings, stringResource(R.string.mascot_settings_desc), navigateToMascotSettings)
        ),
        R.string.settings_group_books to listOf(
            Entry(Icons.Outlined.CollectionsBookmark, R.string.library_settings, stringResource(R.string.library_settings_desc), navigateToLibrarySettings),
            Entry(Icons.Outlined.Explore, R.string.browse_settings, stringResource(R.string.browse_settings_desc), navigateToBrowseSettings),
            // A setting, not a shortcut: it owns which catalog the online
            // screen opens with, named as the screen will pick it.
            Entry(Icons.Outlined.Public, R.string.online_sources_header, onlineSourceName) { showSourcePicker = true }
        ),
        R.string.settings_group_app to listOf(
            Entry(Icons.Outlined.DisplaySettings, R.string.general_settings, stringResource(R.string.general_settings_desc), navigateToGeneralSettings),
            Entry(Icons.Outlined.Info, R.string.about_screen, stringResource(R.string.about_settings_desc), navigateToAbout)
        )
    )

    LazyColumnWithScrollbar(
        Modifier
            .fillMaxSize()
            .padding(top = paddingValues.calculateTopPadding()),
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp)
    ) {
        groups.forEach { (titleRes, entries) ->
            item(key = titleRes) {
                SettingsGroup(title = stringResource(titleRes), modifier = Modifier.padding(bottom = 16.dp)) {
                    entries.forEachIndexed { index, entry ->
                        SettingsRow(
                            title = stringResource(entry.title),
                            subtitle = entry.subtitle,
                            leading = entry.icon,
                            position = rowPosition(index, entries.size),
                            onClick = entry.onClick
                        )
                    }
                }
            }
        }
    }
}

private class Entry(val icon: ImageVector, val title: Int, val subtitle: String, val onClick: () -> Unit)
