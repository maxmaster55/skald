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

class MascotMeaningTest {

    @Test
    fun everyMeaningMapsToALibraryState() {
        MascotMeaning.entries.forEach { assertTrue("${it.name} -> ${it.state}", it.state in BotState.all) }
    }

    @Test
    fun oneStatePerMeaning() {
        assertEquals(MascotMeaning.entries.size, MascotMeaning.entries.map { it.state }.toSet().size)
    }

    @Test
    fun statusTableSpeaksThroughMeanings() {
        assertEquals(BotState.Bulb, mascotExpression(MascotStatus.WORKING, MascotOperation.ANALYSIS))
        assertEquals(BotState.Droplet, mascotExpression(MascotStatus.WORKING, MascotOperation.MODEL_DOWNLOAD))
        assertEquals(BotState.Hourglass, mascotExpression(MascotStatus.SLOW, MascotOperation.AUDIOBOOK))
        assertEquals(BotState.Star, mascotExpression(MascotStatus.SUCCESS, MascotOperation.AUDIOBOOK))
        assertEquals(BotState.Check, mascotExpression(MascotStatus.SUCCESS, MascotOperation.IMPORT))
        assertEquals(BotState.Cross, mascotExpression(MascotStatus.ERROR, MascotOperation.SCAN))
        assertEquals(null, mascotExpression(MascotStatus.IDLE, null))
    }
}
