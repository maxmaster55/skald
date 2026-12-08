/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.mascot

import com.maxmaster.materialmascot.engine.BotState

/**
 * What the app wants the bot to say, and the one state that says it.
 * The body becoming the thing is the first choice; plain faces are kept for
 * calm moments. Beside text an emitting entry falls back to its contained
 * stand-in (see [silhouette]), so pick for the open stage here.
 */
enum class MascotMeaning(val state: BotState) {
    Resting(BotState.Idle),
    Pleased(BotState.Smile),
    // No object says hello; the wave stays.
    Greeting(BotState.Greet),
    Thinking(BotState.Bulb),
    Working(BotState.Gear),
    QuickWork(BotState.Bolt),
    Searching(BotState.Magnifier),
    Downloading(BotState.Droplet),
    Waiting(BotState.Hourglass),
    Playing(BotState.Play),
    Speaking(BotState.Bubble),
    Success(BotState.Check),
    Celebrating(BotState.Star),
    Fond(BotState.Heart),
    Failure(BotState.Cross),
    NothingFound(BotState.Ghost),
    Sleeping(BotState.Moon)
}
