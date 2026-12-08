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
import androidx.compose.ui.zIndex
import com.maxmaster.materialmascot.config.MascotConfig
import com.maxmaster.materialmascot.engine.BotEngine
import com.maxmaster.materialmascot.engine.BotState
import com.skald.presentation.mascot.MascotSilhouette
import com.skald.presentation.mascot.silhouette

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

/** What sits around a bot. Every call site names it, so this file alone decides what may leave the body. */
enum class MascotSurroundings {
    /** Text or other content next to or under the bot: it shows nothing outside its body. */
    BesideText,

    /** Free space all around (splash, empty states): any state may play. */
    Open
}

/** The state to draw: beside text an emitting state gives way to its contained stand-in. */
fun BotState.within(surroundings: MascotSurroundings): BotState = when (surroundings) {
    MascotSurroundings.Open -> this
    MascotSurroundings.BesideText -> when (val shape = silhouette) {
        MascotSilhouette.Contained -> this
        is MascotSilhouette.Emits -> shape.standIn
    }
}

/**
 * Takes a box in the layout and draws the bot's canvas centred over it, unclipped.
 * Beside text the box is the body's own footprint, so the body ends where the text
 * begins; in the open it is the tuned [slot] and the body may overflow it.
 */
fun Modifier.mascotSlot(slot: Dp, surroundings: MascotSurroundings): Modifier {
    val box = when (surroundings) {
        MascotSurroundings.BesideText -> slot * MascotSlot.BODY_PER_SLOT
        MascotSurroundings.Open -> slot
    }
    // Above its siblings: whatever still overflows paints over neighbours, never behind their text.
    return zIndex(1f).size(box).requiredSize(MascotSlot.canvasForSlot(slot))
}

/** The library config for a bot laid out with [mascotSlot] of this config's size, in [surroundings]. */
fun MascotConfig.inSlot(surroundings: MascotSurroundings): MascotConfig =
    copy(size = MascotSlot.canvasForSlot(size), state = state.within(surroundings))
