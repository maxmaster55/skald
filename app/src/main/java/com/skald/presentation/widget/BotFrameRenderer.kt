/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.widget

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.maxmaster.materialmascot.config.MascotConfig
import com.maxmaster.materialmascot.config.MascotPalette
import com.maxmaster.materialmascot.engine.BotEngine
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.engine.EyeStyle
import com.maxmaster.materialmascot.engine.RenderStyle
import kotlin.math.ceil

/**
 * Rasterizes the mascot engine off-screen so home-screen widgets can mirror
 * the user's in-app customizations without a Compose runtime.
 *
 * Uses [BotEngine.render] (native pixels) rather than the retired BotFrame.
 */
object BotFrameRenderer {

    const val KIND_WIDGET_LOOP = "widget_loop"
    const val KIND_WIDGET_MORPH = "widget_morph"

    data class FrameKey(
        val kind: String,
        val state: BotState,
        val fromState: BotState?,
        val bodyColor: Int,
        val eyeColor: Int,
        val eyeStyle: EyeStyle,
        val blink: Float?,
        val motion: Boolean,
        val energy: Float,
        val poseMs: Long,
        val sizePx: Int
    )

    private const val CACHE_MAX_BYTES = 2 shl 20
    private const val MORPH_BASE_MS = 1000L

    private val frameCache = object : LruCache<FrameKey, Bitmap>(CACHE_MAX_BYTES) {
        override fun sizeOf(key: FrameKey, value: Bitmap): Int = value.byteCount
    }

    fun loopSampleMs(state: BotState, index: Int, count: Int): Long {
        val period = state.posePeriodMs
        if (period <= 0L) return 0L
        return period * index / count
    }

    fun morphFrameCount(target: BotState, intervalMs: Int): Int =
        ceil(target.morphSeconds * 1000f / intervalMs).toInt().coerceIn(2, 3)

    fun cachedFrame(key: FrameKey): Bitmap {
        frameCache.get(key)?.let { return it }
        val bitmap = if (key.fromState == null) {
            renderLoopFrame(key)
        } else {
            renderMorphFrame(key)
        }
        frameCache.put(key, bitmap)
        return bitmap
    }

    private fun renderLoopFrame(key: FrameKey): Bitmap {
        val engine = BotEngine(key.state)
        return raster(engine, key, nowMs = key.poseMs)
    }

    private fun renderMorphFrame(key: FrameKey): Bitmap {
        val engine = BotEngine(key.fromState!!)
        engine.setState(key.state, nowMs = MORPH_BASE_MS)
        return raster(engine, key, nowMs = MORPH_BASE_MS + key.poseMs)
    }

    fun render(
        sizePx: Int,
        state: BotState,
        bodyColor: Int,
        eyeColor: Int,
        eyeStyle: EyeStyle,
        blinkScale: Float? = null,
        nowMs: Long = 1000L,
        motion: Boolean = true,
        energy: Float = 1f
    ): Bitmap {
        val key = FrameKey(
            kind = "direct",
            state = state,
            fromState = null,
            bodyColor = bodyColor,
            eyeColor = eyeColor,
            eyeStyle = eyeStyle,
            blink = blinkScale,
            motion = motion,
            energy = energy,
            poseMs = nowMs,
            sizePx = sizePx
        )
        return raster(BotEngine(state), key, nowMs)
    }

    fun render(config: MascotConfig, sizePx: Int, blink: Boolean = false): Bitmap =
        render(
            sizePx = sizePx,
            state = config.state,
            bodyColor = config.color.toArgb(),
            eyeColor = config.eyeColor.toArgb(),
            eyeStyle = config.eyeStyle,
            blinkScale = if (blink) 0.08f else null
        )

    private fun raster(engine: BotEngine, key: FrameKey, nowMs: Long): Bitmap {
        val size = key.sizePx.coerceAtLeast(1)
        val pixels = IntArray(size * size)
        val body = Color(key.bodyColor)
        val style = RenderStyle(
            eyeStyle = key.eyeStyle,
            palette = MascotPalette(
                outline = body,
                shadow = body,
                base = body,
                highlight = body,
                eye = Color(key.eyeColor),
            ),
            life = key.motion,
        )
        engine.render(nowMs = nowMs, sizePx = size, out = pixels, style = style)
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }
}
