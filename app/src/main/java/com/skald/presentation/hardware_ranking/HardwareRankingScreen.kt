/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.hardware_ranking

import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skald.presentation.navigator.Screen
import com.skald.ui.hardware_ranking.HardwareRankingContent
import com.skald.ui.navigator.LocalNavigator
import kotlinx.parcelize.Parcelize

/** Every downloaded model, ranked fastest to slowest within its own job. */
@Parcelize
data object HardwareRankingScreen : Screen, Parcelable {

    @Composable
    override fun Content() {
        val screenModel = hiltViewModel<HardwareRankingModel>()
        val navigator = LocalNavigator.current
        val state = screenModel.state.collectAsStateWithLifecycle()

        // First time this screen has ever had anything to show: run the sweep
        // without making the user find the button first. Never re-fires on a
        // later visit — by then there is something to look at already, and a
        // multi-minute sweep is not something to launch again just because the
        // user came back to read a number they already have.
        LaunchedEffect(Unit) {
            val empty = state.value.rankedByJob.isEmpty() && state.value.untested.isEmpty()
            if (empty && !state.value.benchmarking) screenModel.runBenchmark()
        }

        HardwareRankingContent(
            state = state.value,
            onRunBenchmark = screenModel::runBenchmark,
            onBack = { navigator.pop() }
        )
    }
}
