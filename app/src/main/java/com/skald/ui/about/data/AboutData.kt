/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.about.data

import kotlinx.collections.immutable.persistentListOf
import com.skald.R
import com.skald.ui.about.model.Badge

object AboutData {
    const val SOURCE_CODE_URL = "https://github.com/maxmaster55/skald"

    const val BLOUB_URL = "https://github.com/jeremy-prt/bloub"

    val badges = persistentListOf(
        Badge(
            id = "github",
            drawable = R.drawable.github,
            imageVector = null,
            contentDescription = R.string.github_badge,
            url = "https://github.com/maxmaster55/skald"
        )
    )
}