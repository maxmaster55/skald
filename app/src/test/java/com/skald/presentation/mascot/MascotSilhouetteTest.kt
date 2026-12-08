/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.mascot

import com.maxmaster.materialmascot.engine.BotState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MascotSilhouetteTest {

    @Test
    fun everyLibraryStateIsClassified() {
        // Forces every state through the table; the count pins the split read from state.rs.
        val emitting = BotState.all.count { it.silhouette is MascotSilhouette.Emits }
        val contained = BotState.all.count { it.silhouette == MascotSilhouette.Contained }
        assertEquals(49, BotState.all.size)
        assertEquals(31, emitting)
        assertEquals(18, contained)
    }

    @Test
    fun everyStandInIsContained() {
        for (state in BotState.all) {
            val silhouette = state.silhouette
            if (silhouette is MascotSilhouette.Emits) {
                assertTrue(
                    "$state stands in with ${silhouette.standIn}, which emits",
                    silhouette.standIn.silhouette == MascotSilhouette.Contained
                )
            }
        }
    }
}
