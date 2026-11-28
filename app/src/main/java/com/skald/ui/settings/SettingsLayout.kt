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
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalLibrary
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.theme.SkaldSpacing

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
    navigateToPluginSettings: () -> Unit,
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

    LazyColumnWithScrollbar(
        Modifier
            .fillMaxSize()
            .padding(top = paddingValues.calculateTopPadding()),
        state = listState,
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        item {
            SettingsGroupTitle(stringResource(R.string.settings_group_listen_read))
        }
        item {
            SettingsLayoutItem(
                icon = Icons.Outlined.AutoAwesome,
                title = stringResource(id = R.string.listening_voices_settings),
                description = stringResource(id = R.string.ai_voice_settings_desc)
            ) {
                navigateToAiVoiceSettings()
            }
        }
        item {
            SettingsLayoutItem(
                icon = Icons.Outlined.LocalLibrary,
                title = stringResource(id = R.string.reader_settings),
                description = stringResource(id = R.string.reader_settings_desc)
            ) {
                navigateToReaderSettings()
            }
        }
        item {
            SettingsLayoutItem(
                icon = Icons.Outlined.CollectionsBookmark,
                title = stringResource(id = R.string.library_settings),
                description = stringResource(id = R.string.library_settings_desc)
            ) {
                navigateToLibrarySettings()
            }
        }
        item {
            SettingsGroupTitle(stringResource(R.string.settings_group_personalize))
        }
        item {
            SettingsLayoutItem(
                icon = Icons.Outlined.Palette,
                title = stringResource(id = R.string.appearance_settings),
                description = stringResource(id = R.string.appearance_settings_desc)
            ) {
                navigateToAppearanceSettings()
            }
        }
        item {
            SettingsLayoutItem(
                icon = Icons.Outlined.Face,
                title = stringResource(id = R.string.mascot_settings),
                description = stringResource(id = R.string.mascot_settings_desc)
            ) {
                navigateToMascotSettings()
            }
        }
        item {
            SettingsGroupTitle(stringResource(R.string.settings_group_sources))
        }
        item {
            SettingsLayoutItem(
                icon = Icons.Outlined.Explore,
                title = stringResource(id = R.string.browse_settings),
                description = stringResource(id = R.string.browse_settings_desc)
            ) {
                navigateToBrowseSettings()
            }
        }
        item {
            // A setting, not a shortcut: browsing already has the globe in the
            // Browse top bar, so this row owns the one thing that is actually
            // a preference — which catalog the online screen opens with.
            SettingsLayoutItem(
                icon = Icons.Outlined.Public,
                title = stringResource(id = R.string.online_sources_header),
                // Empty preference means "let the app pick", and the online
                // screen picks the first catalog — so name that one rather
                // than showing a generic blurb the screen disagrees with.
                description = (SourceCatalog.byId[settings.onlineSource.value]
                    ?: SourceCatalog.all.firstOrNull())?.name
                    ?: stringResource(id = R.string.online_settings_desc)
            ) {
                showSourcePicker = true
            }
        }
        item {
            SettingsLayoutItem(
                icon = Icons.Outlined.Extension,
                title = stringResource(id = R.string.plugins_settings),
                description = stringResource(id = R.string.plugins_settings_desc)
            ) {
                navigateToPluginSettings()
            }
        }
        item {
            SettingsGroupTitle(stringResource(R.string.settings_group_app))
        }
        item {
            SettingsLayoutItem(
                icon = Icons.Outlined.DisplaySettings,
                title = stringResource(id = R.string.general_settings),
                description = stringResource(id = R.string.general_settings_desc)
            ) {
                navigateToGeneralSettings()
            }
        }
        item {
            SettingsLayoutItem(
                icon = Icons.Outlined.Info,
                title = stringResource(id = R.string.about_screen),
                description = stringResource(id = R.string.about_settings_desc)
            ) {
                navigateToAbout()
            }
        }
    }
}

@Composable
private fun SettingsGroupTitle(text: String) {
    StyledText(
        text = text,
        modifier = Modifier.padding(
            start = 24.dp,
            end = 24.dp,
            top = SkaldSpacing.section,
            bottom = SkaldSpacing.small
        ),
        style = MaterialTheme.typography.titleSmall.copy(
            color = MaterialTheme.colorScheme.primary
        )
    )
}
