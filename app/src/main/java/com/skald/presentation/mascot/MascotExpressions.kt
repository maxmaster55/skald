/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.mascot

import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.live.MascotStatus as BusStatus

/**
 * THE shared action-to-expression table used by both the in-app bots
 * and the home-screen widget.
 */
fun mascotExpression(status: MascotStatus?, operation: MascotOperation?): BotState? {
    val meaning = when (status) {
        MascotStatus.WORKING -> when (operation) {
            MascotOperation.ANALYSIS, MascotOperation.HARDWARE_TEST -> MascotMeaning.Thinking
            MascotOperation.AUDIOBOOK -> MascotMeaning.Working
            MascotOperation.IMPORT, MascotOperation.SCAN -> MascotMeaning.QuickWork
            MascotOperation.MODEL_DOWNLOAD -> MascotMeaning.Downloading
            MascotOperation.NARRATION -> MascotMeaning.Playing
            MascotOperation.CHAT -> MascotMeaning.Speaking
            null -> MascotMeaning.Working
        }
        // Long hauls are not confusing, they are just long.
        MascotStatus.SLOW -> MascotMeaning.Waiting
        // Finishing a forty-minute job deserves more than the tick a file import gets.
        MascotStatus.SUCCESS -> when (operation) {
            MascotOperation.AUDIOBOOK, MascotOperation.ANALYSIS -> MascotMeaning.Celebrating
            else -> MascotMeaning.Success
        }
        MascotStatus.ERROR -> MascotMeaning.Failure
        else -> null
    }
    return meaning?.state
}

/** The library status bus carries no operation, so it gets the operation-free row of the table. */
fun mascotExpression(status: BusStatus): BotState? = when (status) {
    BusStatus.IDLE -> null
    BusStatus.WORKING -> mascotExpression(MascotStatus.WORKING, null)
    BusStatus.SLOW -> mascotExpression(MascotStatus.SLOW, null)
    BusStatus.SUCCESS -> mascotExpression(MascotStatus.SUCCESS, null)
    BusStatus.ERROR -> mascotExpression(MascotStatus.ERROR, null)
}
