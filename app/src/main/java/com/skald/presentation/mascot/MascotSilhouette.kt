/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.mascot

import com.maxmaster.materialmascot.engine.BotState

/**
 * Whether a state stays inside the bot's body or paints beyond it.
 *
 * MascotConfig has no switch for props, so Skald keeps this table. Read off
 * `pose()` in mascot-core/src/state.rs: a state emits when it pushes a prop,
 * an off-body dot (`on = false`), a ring, or Greet's waving hand.
 */
sealed interface MascotSilhouette {
    /** Only the body's shape, eyes and motion change. */
    data object Contained : MascotSilhouette

    /** Draws outside the body; [standIn] is the contained state with the same meaning. */
    data class Emits(val standIn: BotState) : MascotSilhouette
}

// Exhaustive on purpose: a state added to the library breaks the build here
// until someone classifies it.
val BotState.silhouette: MascotSilhouette
    get() = when (this) {
        BotState.Idle, BotState.Smile, BotState.Laugh, BotState.Silly,
        BotState.Heart, BotState.Droplet, BotState.Ghost, BotState.Bubble, BotState.Gear,
        BotState.Flame, BotState.Cross, BotState.Magnifier, BotState.Hourglass, BotState.Cat,
        BotState.Egg, BotState.Hexagon, BotState.Play, BotState.Exclaim -> MascotSilhouette.Contained

        BotState.Listening -> MascotSilhouette.Emits(BotState.Idle)
        BotState.Thinking -> MascotSilhouette.Emits(BotState.Gear)
        BotState.Working -> MascotSilhouette.Emits(BotState.Gear)
        BotState.Responding -> MascotSilhouette.Emits(BotState.Bubble)
        BotState.Narrating -> MascotSilhouette.Emits(BotState.Play)
        BotState.Reading -> MascotSilhouette.Emits(BotState.Play)
        BotState.Alert -> MascotSilhouette.Emits(BotState.Exclaim)
        BotState.Notify -> MascotSilhouette.Emits(BotState.Exclaim)
        BotState.Happy -> MascotSilhouette.Emits(BotState.Smile)
        BotState.Wink -> MascotSilhouette.Emits(BotState.Smile)
        BotState.Excited -> MascotSilhouette.Emits(BotState.Laugh)
        BotState.Love -> MascotSilhouette.Emits(BotState.Heart)
        BotState.Proud -> MascotSilhouette.Emits(BotState.Smile)
        BotState.Greet -> MascotSilhouette.Emits(BotState.Smile)
        BotState.Confused -> MascotSilhouette.Emits(BotState.Silly)
        BotState.Sad -> MascotSilhouette.Emits(BotState.Droplet)
        BotState.Sleepy -> MascotSilhouette.Emits(BotState.Idle)
        BotState.Angry -> MascotSilhouette.Emits(BotState.Flame)
        BotState.Dizzy -> MascotSilhouette.Emits(BotState.Silly)
        BotState.Star -> MascotSilhouette.Emits(BotState.Heart)
        BotState.Cloud -> MascotSilhouette.Emits(BotState.Droplet)
        BotState.Bulb -> MascotSilhouette.Emits(BotState.Gear)
        BotState.Moon -> MascotSilhouette.Emits(BotState.Idle)
        BotState.Bolt -> MascotSilhouette.Emits(BotState.Flame)
        BotState.Diamond -> MascotSilhouette.Emits(BotState.Hexagon)
        BotState.Bell -> MascotSilhouette.Emits(BotState.Exclaim)
        BotState.Check -> MascotSilhouette.Emits(BotState.Smile)
        BotState.Burst -> MascotSilhouette.Emits(BotState.Smile)
        BotState.Comet -> MascotSilhouette.Emits(BotState.Droplet)
        BotState.Orbit -> MascotSilhouette.Emits(BotState.Play)
        BotState.Swirl -> MascotSilhouette.Emits(BotState.Idle)
    }
