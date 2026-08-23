/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.navigator

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.foundation.layout.Box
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
import com.skald.presentation.mascot.MascotStatusController
import com.skald.ui.main.MascotStatusHost
import androidx.compose.ui.Alignment
import com.skald.presentation.mascot.MascotAction
import com.skald.presentation.mascot.LocalMascotActionSink
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider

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

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            if (!tabletUI) navigationBar()
        },
        containerColor = MaterialTheme.colorScheme.surface
    ) { paddingValues ->
        Row(
            modifier = Modifier
                .fillMaxSize()
        ) {
            if (tabletUI) navigationRail()

            // One holder shared by the tab content and the pill beside it:
            // screens write their action in, the pill reads it out.
            val mascotAction = remember { mutableStateOf<MascotAction?>(null) }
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
                CompositionLocalProvider(LocalMascotActionSink provides mascotAction) {
                    AnimatedContent(
                        targetState = currentTab,
                        transitionSpec = transitionSpec,
                        content = {
                            content(it)
                        }
                    )
                }
                // Chat owns a larger, persistent companion inside its layout;
                // other tabs use this compact app-wide status surface. The
                // pill would overlap chat text there, so it stays hidden.
                if (showMascot && currentTab !is ChatScreen) {
                  CompositionLocalProvider(LocalMascotActionSink provides mascotAction) {
                    MascotStatusHost(
                        controller = mascotStatusController,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                    )
                  }
                }
            }
        }
    }
}
