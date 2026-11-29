/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.widget

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.maxmaster.materialmascot.engine.BotEngine
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.engine.EyeStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The home-screen widget rasterizes through the material-mascot Rust core
 * over JNI; on a device this proves the .so is packaged for the ABI and that
 * frames come back as a drawn ball rather than the transparent fallback.
 */
@RunWith(AndroidJUnit4::class)
class BotFrameRendererDeviceTest {

    private val body = 0xFF42618A.toInt()

    private fun key(state: BotState, from: BotState? = null, poseMs: Long = 0L) =
        BotFrameRenderer.FrameKey(
            kind = if (from == null) BotFrameRenderer.KIND_WIDGET_LOOP else BotFrameRenderer.KIND_WIDGET_MORPH,
            state = state,
            fromState = from,
            bodyColor = body,
            eyeColor = Color.WHITE,
            eyeStyle = EyeStyle.CLASSIC,
            poseMs = poseMs,
            sizePx = 128
        )

    @Test
    fun loopFrameDrawsAnOpaqueBallOnATransparentCanvas() {
        assertNull("native mascot core failed to load", BotEngine.nativeError)
        val frame = BotFrameRenderer.cachedFrame(key(BotState.Idle))
        assertEquals(128, frame.width)
        // Below the eyes, inside the ball (radius = 0.6 of the half-side).
        assertEquals(255, Color.alpha(frame.getPixel(64, 84)))
        assertEquals(0, Color.alpha(frame.getPixel(2, 2)))
    }

    @Test
    fun loopFramesMoveAcrossThePosePeriod() {
        val state = BotState.Working
        val first = BotFrameRenderer.cachedFrame(key(state, poseMs = 0L))
        val mid = BotFrameRenderer.cachedFrame(
            key(state, poseMs = BotFrameRenderer.loopSampleMs(state, 4, 8))
        )
        assertFalse("pose frames should differ", first.sameAs(mid))
    }

    @Test
    fun morphFrameRenders() {
        val frame = BotFrameRenderer.cachedFrame(key(BotState.Happy, from = BotState.Idle, poseMs = 170L))
        assertEquals(255, Color.alpha(frame.getPixel(64, 84)))
    }
}
