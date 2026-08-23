/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.mascot

import com.maxmaster.materialmascot.engine.BotState

/**
 * THE shared action-to-expression table used by both the in-app bots
 * and the home-screen widget.
 */
fun mascotExpression(status: MascotStatus?, operation: MascotOperation?): BotState? {
    return when (status) {
        MascotStatus.WORKING -> when (operation) {
            MascotOperation.ANALYSIS, MascotOperation.HARDWARE_TEST -> BotState.Thinking
            MascotOperation.AUDIOBOOK, MascotOperation.IMPORT, MascotOperation.SCAN -> BotState.Working
            // A download is rings pulling in, and narration has its own state —
            // both used to fall back to Listening, which reads as "waiting for you".
            MascotOperation.MODEL_DOWNLOAD -> BotState.Orbit
            MascotOperation.NARRATION -> BotState.Narrating
            MascotOperation.CHAT -> BotState.Responding
            null -> BotState.Working
        }
        // Long hauls are not confusing, they are just long: the bot settles in
        // rather than looking puzzled at its own progress bar.
        MascotStatus.SLOW -> when (operation) {
            MascotOperation.MODEL_DOWNLOAD, MascotOperation.AUDIOBOOK -> BotState.Sleepy
            else -> BotState.Confused
        }
        // Finishing a forty-minute job deserves more than the same nod a file
        // import gets.
        MascotStatus.SUCCESS -> when (operation) {
            // A finished audiobook or analysis earns the confetti.
            MascotOperation.AUDIOBOOK, MascotOperation.ANALYSIS -> BotState.Burst
            // A model landing is quieter: it settles, pleased with itself.
            MascotOperation.MODEL_DOWNLOAD -> BotState.Proud
            else -> BotState.Smile
        }
        // Same asymmetry the other way: losing a long job is a disappointment,
        // a failed scan is just an alert.
        MascotStatus.ERROR -> when (operation) {
            MascotOperation.AUDIOBOOK, MascotOperation.ANALYSIS, MascotOperation.MODEL_DOWNLOAD ->
                BotState.Sad
            else -> BotState.Alert
        }
        else -> null
    }
}
