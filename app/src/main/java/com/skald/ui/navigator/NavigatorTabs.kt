/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.navigator

import com.skald.R

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import com.skald.presentation.navigator.Screen
import com.skald.presentation.chat.ChatScreen
import com.skald.ui.common.helpers.LocalActivity
import com.skald.ui.common.helpers.LocalSettings
import com.skald.presentation.mascot.MascotStatusController
import com.skald.ui.main.MascotStatusHost
import androidx.compose.ui.Alignment
import com.skald.presentation.mascot.MascotAction
import com.skald.presentation.mascot.LocalMascotActionSink
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.presentation.player.NowListeningModel
import com.skald.presentation.player.PlayerScreen
import com.skald.ui.common.components.listening.NowListeningDock

@OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
@Composable
fun NavigatorTabs(
    currentTab: Screen,
    transitionSpec: AnimatedContentTransitionScope<Screen>.() -> ContentTransform,
    navigationBar: @Composable () -> Unit,
    navigationRail: @Composable () -> Unit,
    mascotStatusController: MascotStatusController,
    showMascot: Boolean = true,
    content: @Composable (Screen) -> Unit
) {
    val windowClass = calculateWindowSizeClass(activity = LocalActivity.current)
    val tabletUI = remember(windowClass) {
        windowClass.widthSizeClass != WindowWidthSizeClass.Compact
    }
    val layoutDirection = LocalLayoutDirection.current
    val navigator = LocalNavigator.current
    val listeningModel = hiltViewModel<NowListeningModel>()
    val listeningState = listeningModel.state.collectAsStateWithLifecycle()
    // One holder shared by the tab content, the pill beside it, and the
    // navigation bar below it: screens write their action in, whichever
    // companion is on screen reads it out. Provided above the Scaffold
    // because bottomBar composes outside the content lambda — a provider
    // scoped in there could never reach the navigation bar.
    val mascotAction = remember { mutableStateOf<MascotAction?>(null) }
    // The companion in the navigation bar IS the companion; floating a second
    // one over the content would put two bots on screen at once.
    // Only the compact layout actually draws a bottom bar — the tablet/
    // landscape branch swaps it for a navigation rail, which has no companion
    // slot. Without the tabletUI guard, choosing "Navigation bar" (offered
    // prominently during setup) deleted the companion from the app entirely
    // on those screens, with nothing on screen to explain where it went.
    val mascotInNavBar = !tabletUI &&
        LocalSettings.current.mascotPlacement.value == "NAV_BAR"

    CompositionLocalProvider(LocalMascotActionSink provides mascotAction) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (!tabletUI) {
                Column {
                    NowListeningDock(
                        state = listeningState.value,
                        onOpenPlayer = { navigator.push(PlayerScreen) },
                        onTogglePlayPause = listeningModel::togglePlayPause
                    )
                    navigationBar()
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface
    ) { paddingValues ->
        Row(
            modifier = Modifier
                .fillMaxSize()
        ) {
            if (tabletUI) navigationRail()

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .padding(
                        end = paddingValues.calculateEndPadding(layoutDirection),
                        bottom = paddingValues.calculateBottomPadding(),
                        start = if (!tabletUI) paddingValues.calculateStartPadding(layoutDirection)
                        else 0.dp
                    )
            ) {
                AnimatedContent(
                    targetState = currentTab,
                    transitionSpec = transitionSpec,
                    content = {
                        content(it)
                    }
                )
                // Chat owns a larger, persistent companion inside its layout;
                // other tabs use this compact app-wide status surface. The
                // pill would overlap chat text there, so it stays hidden.
                if (showMascot && currentTab !is ChatScreen && !mascotInNavBar) {
                    MascotStatusHost(
                        controller = mascotStatusController,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp),
                        defaultAction = MascotAction(R.string.mascot_action_chat) {
                            navigator.push(ChatScreen())
                        }
                    )
                }
            }
        }
    }
    }
}
