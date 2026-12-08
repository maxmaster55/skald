/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.ui.main

import com.maxmaster.materialmascot.engine.BotState
import com.skald.presentation.mascot.MascotSilhouette
import com.skald.presentation.mascot.silhouette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MascotSurroundingsTest {

    @Test
    fun besideTextNeverShowsAnEmittingState() {
        for (state in BotState.all) {
            val shown = state.within(MascotSurroundings.BesideText)
            assertTrue("$state shows $shown beside text", shown.silhouette == MascotSilhouette.Contained)
        }
    }

    @Test
    fun besideTextKeepsContainedStates() {
        BotState.all.filter { it.silhouette == MascotSilhouette.Contained }
            .forEach { assertEquals(it, it.within(MascotSurroundings.BesideText)) }
    }

    @Test
    fun openShowsEveryStateAsRequested() {
        BotState.all.forEach { assertEquals(it, it.within(MascotSurroundings.Open)) }
    }
}
