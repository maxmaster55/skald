/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.browse

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.maxmaster.materialmascot.live.BotStage
import com.skald.R
import com.skald.presentation.browse.BrowseEvent
import com.skald.ui.common.components.common.AnimatedVisibility
import com.skald.ui.common.components.placeholder.EmptyPlaceholder
import com.skald.ui.main.CompanionBot
import com.skald.ui.theme.Transitions

@Composable
fun BoxScope.BrowseEmptyPlaceholder(
    filesEmpty: Boolean,
    dialogHidden: Boolean,
    isLoading: Boolean,
    isRefreshing: Boolean,
    navigateToBrowseSettings: (BrowseEvent.OnNavigateToBrowseSettings) -> Unit
) {
    AnimatedVisibility(
        visible = !isLoading
                && dialogHidden
                && filesEmpty
                && !isRefreshing,
        modifier = Modifier.align(Alignment.Center),
        enter = Transitions.DefaultTransitionIn,
        exit = Transitions.NoExitAnimation
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // The mascot is the empty-state visual here too; the floating
            // pill steps aside while it is on stage.
            DisposableEffect(Unit) {
                BotStage.enter()
                onDispose { BotStage.exit() }
            }
            CompanionBot(
                size = 120.dp,
                modifier = Modifier.padding(bottom = 12.dp)
            )
            EmptyPlaceholder(
                message = stringResource(id = R.string.browse_empty),
                actionTitle = stringResource(id = R.string.set_up_scanning),
                action = {
                    navigateToBrowseSettings(BrowseEvent.OnNavigateToBrowseSettings)
                }
            )
        }
    }
}
