/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.main

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.maxmaster.materialmascot.config.MascotConfig
import com.maxmaster.materialmascot.engine.BotEngine

/**
 * Every bot size in Skald names its slot: the box the bot takes in the layout.
 * The slots were tuned against the vector renderer that material-mascot had
 * before b75aa30, which drew the ball at radius `slot * 100/158`, centred and
 * unclipped, so the ball overflowed its slot. The Rust renderer paints the ball
 * at [BotEngine.RADIUS_FRACTION] of the bitmap half-side and keeps the rest for
 * ears, props and motion. Rendering a bigger bitmap that overflows the slot
 * restores the tuned ball without moving any neighbour.
 */
object MascotSlot {
    /** Ball diameter per unit of slot that the vector renderer drew. */
    const val BODY_PER_SLOT: Float = 200f / 158f

    /** Bitmap side at which the library's ball is [body] across. */
    fun canvasFor(body: Dp): Dp = body / BotEngine.RADIUS_FRACTION

    fun canvasForSlot(slot: Dp): Dp = canvasFor(slot * BODY_PER_SLOT)
}

/** Takes a [slot]-sized box in the layout and draws the bot's canvas centred over it, unclipped. */
fun Modifier.mascotSlot(slot: Dp): Modifier = size(slot).requiredSize(MascotSlot.canvasForSlot(slot))

/** The library config for a bot laid out with [mascotSlot] of this config's size. */
fun MascotConfig.inSlot(): MascotConfig = copy(size = MascotSlot.canvasForSlot(size))
