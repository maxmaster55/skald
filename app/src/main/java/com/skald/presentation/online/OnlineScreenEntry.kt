/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.online

import android.os.Parcelable
import androidx.compose.runtime.Composable
import com.skald.presentation.navigator.Screen
import com.skald.ui.online.OnlineScreenContent
import kotlinx.parcelize.Parcelize

/**
 * Online source catalogs: search, browse, and download books into the local
 * library, where they behave exactly like imported files.
 */
@Parcelize
data object OnlineScreen : Screen, Parcelable {

    @Composable
    override fun Content() {
        OnlineScreenContent()
    }
}
