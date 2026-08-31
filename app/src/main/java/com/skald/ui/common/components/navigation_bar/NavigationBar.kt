/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.common.components.navigation_bar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.NavigationBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maxmaster.materialmascot.live.BotStage
import com.skald.R
import com.skald.presentation.mascot.LocalMascotActionSink
import com.skald.presentation.navigator.NavigatorItem
import com.skald.ui.common.helpers.LocalSettings
import com.skald.ui.main.CompanionBot
import com.skald.ui.navigator.LocalNavigator
import com.skald.presentation.chat.ChatScreen

@Composable
fun NavigationBar(tabs: List<NavigatorItem>, showLabels: Boolean) {
    val navigator = LocalNavigator.current
    val settings = LocalSettings.current
    val lastItem = navigator.lastItem.collectAsStateWithLifecycle()

    val currentTab = remember { mutableStateOf(lastItem.value) }
    LaunchedEffect(lastItem.value) {
        if (tabs.any { it.screen::class == lastItem.value::class }) {
            currentTab.value = lastItem.value
        }
    }

    // The companion can live here instead of floating over the content. Only
    // then does it claim a slot: an empty weighted Box would shove the tabs
    // off-centre for a bot that is not being drawn.
    val inNavBar = settings.mascotPlacement.value == "NAV_BAR" &&
        settings.mascotEnabled.value
    val splitAt = if (inNavBar) tabs.size / 2 else tabs.size

    NavigationBar {
        tabs.take(splitAt).forEach { Tab(it, currentTab.value, showLabels, navigator) }
        if (inNavBar) NavBarCompanion()
        tabs.drop(splitAt).forEach { Tab(it, currentTab.value, showLabels, navigator) }
    }
}

@Composable
private fun RowScope.Tab(
    tab: NavigatorItem,
    current: com.skald.presentation.navigator.Screen,
    showLabels: Boolean,
    navigator: com.skald.presentation.navigator.Navigator
) {
    NavigationBarItem(
        item = tab,
        isSelected = current::class == tab.screen::class,
        showLabel = showLabels
    ) {
        navigator.push(tab.screen)
    }
}

/**
 * The companion, sitting between the tabs. Tapping it fires whatever the
 * current screen published through [LocalMascotActionSink] — the same action
 * the floating pill would run, so the two placements behave identically.
 *
 * Yields to a screen drawing its own big companion, exactly as
 * [com.skald.ui.main.MascotStatusHost] does — the resume card on the library
 * tab and both empty-state placeholders claim the stage while the bar is
 * still on screen, so without this the app's own landing screen shows two
 * bots at once. The slot stays reserved rather than disappearing: pull-to-
 * refresh claims the stage for about a second, and releasing the width would
 * jolt the tabs sideways and back every time.
 */
@Composable
private fun RowScope.NavBarCompanion() {
    val action = LocalMascotActionSink.current?.value
    val navigator = LocalNavigator.current
    Box(
        modifier = Modifier.weight(1f),
        contentAlignment = Alignment.Center
    ) {
        if (!BotStage.bigCompanionOnStage) {
            CompanionBot(
                size = 40.dp,
                contentDescription = stringResource(action?.label ?: R.string.mascot_action_chat),
                onClick = action?.onClick ?: { navigator.push(ChatScreen()) }
            )
        }
    }
}
