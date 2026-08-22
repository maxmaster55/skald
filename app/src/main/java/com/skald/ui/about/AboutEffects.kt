/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.about

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.core.net.toUri
import kotlinx.coroutines.flow.SharedFlow
import com.skald.R
import com.skald.presentation.about.AboutEffect
import com.skald.presentation.credits.CreditsScreen
import com.skald.presentation.licenses.LicensesScreen
import com.skald.ui.common.helpers.LocalActivity
import com.skald.ui.common.helpers.launchActivity
import com.skald.ui.common.helpers.showToast
import com.skald.ui.navigator.LocalNavigator

@Composable
fun AboutEffects(effects: SharedFlow<AboutEffect>) {
    val navigator = LocalNavigator.current
    val activity = LocalActivity.current

    LaunchedEffect(effects, activity, navigator) {
        effects.collect { effect ->
            when (effect) {
                is AboutEffect.OnNavigateToBrowserPage -> {
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        effect.page.toUri()
                    )

                    intent.launchActivity(activity) {
                        activity.getString(R.string.error_no_browser)
                            .showToast(context = activity, longToast = false)
                    }
                }

                is AboutEffect.OnNavigateToLicenses -> {
                    navigator.push(LicensesScreen)
                }

                is AboutEffect.OnNavigateToCredits -> {
                    navigator.push(CreditsScreen)
                }

                is AboutEffect.OnNavigateBack -> {
                    navigator.pop()
                }
            }
        }
    }
}