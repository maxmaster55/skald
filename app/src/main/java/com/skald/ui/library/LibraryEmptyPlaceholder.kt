/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.skald.presentation.mascot.MascotMeaning
import com.skald.R
import com.skald.presentation.library.LibraryEvent
import com.maxmaster.materialmascot.live.BotStage
import com.skald.ui.common.components.placeholder.EmptyPlaceholder
import com.skald.ui.main.CompanionBot
import com.skald.ui.main.MascotSurroundings
import com.skald.ui.theme.Transitions
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.skald.presentation.online.OnlineSearchBus
import com.skald.ui.common.components.common.StyledText
import com.skald.ui.navigator.LocalNavigator
import com.skald.presentation.online.OnlineScreen

@Composable
fun BoxScope.LibraryEmptyPlaceholder(
    isLoading: Boolean,
    isRefreshing: Boolean,
    isBooksEmpty: Boolean,
    searchQuery: String = "",
    navigateToBrowse: (LibraryEvent.OnNavigateToBrowse) -> Unit
) {
    val busy = isLoading || isRefreshing
    val navigator = LocalNavigator.current
    val onSearchOnline: (String) -> Unit = { query ->
        OnlineSearchBus.request(query)
        navigator?.push(OnlineScreen)
    }
    AnimatedVisibility(
        visible = isBooksEmpty,
        modifier = Modifier.align(Alignment.Center),
        enter = Transitions.DefaultTransitionIn,
        exit = Transitions.NoExitAnimation
    ) {
        // Pulls still work from here: EmptyPlaceholder below carries its own
        // verticalScroll, which already joins the nested-scroll chain and
        // forwards drags up to the Scaffold's pullRefresh connection.
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // This companion owns the stage: the floating status pill hides
            // while the placeholder is visible (one bot per screen).
            DisposableEffect(Unit) {
                val stageClaim = BotStage.enter()
                onDispose { BotStage.exit(stageClaim) }
            }
            if (!busy && searchQuery.isNotBlank()) {
                // Search matched nothing: the bot shrugs and offers the
                // catalogs instead of a dead end. It replaces the dozing
                // empty-shelf bot — one mascot per state, never two.
                CompanionBot(
                    size = 96.dp,
                    surroundings = MascotSurroundings.Open,
                    state = MascotMeaning.NothingFound.state,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                StyledText(
                    text = stringResource(R.string.library_no_matches, "\"$searchQuery\""),
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.padding(bottom = 16.dp)
                )
                // Nothing on the shelf matched — the catalogs are exactly
                // what the reader wants next, so answer with them here
                // rather than only offering another screen to go and look.
                LibraryOnlineResults(query = searchQuery)
                FilledTonalButton(onClick = { onSearchOnline(searchQuery) }) {
                    Icon(
                        imageVector = Icons.Outlined.TravelExplore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.online_search_suggest_btn, searchQuery))
                }
            } else {
                // The mascot IS the empty-state visual; no stock icon above it.
                // Dozing rather than blank-faced: an empty shelf is the bot
                // with nothing to read, not the bot with nothing to say.
                CompanionBot(
                    size = 120.dp,
                    surroundings = MascotSurroundings.Open,
                    state = if (busy) MascotMeaning.Downloading.state else MascotMeaning.Sleeping.state,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                if (!busy) {
                    EmptyPlaceholder(
                        message = stringResource(id = R.string.library_empty),
                        actionTitle = stringResource(id = R.string.add_book)
                    ) {
                        navigateToBrowse(LibraryEvent.OnNavigateToBrowse)
                    }
                }
            }
        }
    }
}
