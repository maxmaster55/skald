/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.widget

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import com.maxmaster.materialmascot.config.MascotPalette
import com.maxmaster.materialmascot.engine.BotEngine
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.engine.EyeStyle
import com.maxmaster.materialmascot.engine.RenderStyle
import kotlin.math.ceil

/**
 * Rasterizes the mascot off-screen so home-screen widgets can mirror the
 * user's in-app customizations (eye style, colors, expression) without a
 * Compose runtime. The pixels come straight from the material-mascot Rust core
 * ([BotEngine.render]), so a widget frame is the image the in-app bot draws.
 *
 * Widget frames come in two flavors, both built to tile forever:
 *
 *  - **Loop frames** sample the pose clock at `i·P/N` where `P` is the state's
 *    own animation period ([BotState.posePeriodMs]), so the cycle wraps at the
 *    flipper boundary. The core's aperiodic idle life (gaze jumps, blinks) is
 *    switched off ([RenderStyle.life] = false): it would break the wrap.
 *  - **Morph frames** use the engine's real transition: a fresh engine starts
 *    on the previous state and [BotEngine.setState] blends into the new one
 *    over [BotEngine.MORPH_MS]. They play once per expression change.
 */
object BotFrameRenderer {

    /** Frame kinds namespacing widget consumers in the shared cache. */
    const val KIND_WIDGET_LOOP = "widget_loop"
    const val KIND_WIDGET_MORPH = "widget_morph"

    /**
     * Fully identifies one rasterizable frame; equal keys are guaranteed to
     * produce identical pixels. [fromState] != null marks a morph frame whose
     * blend runs from that state into [state] over [poseMs] of local time.
     * [sizePx] pins the raster resolution so differently sized consumers can
     * never receive each other's cached bits.
     */
    data class FrameKey(
        val kind: String,
        val state: BotState,
        val fromState: BotState?,
        val bodyColor: Int,
        val eyeColor: Int,
        val eyeStyle: EyeStyle,
        /** Local state time sampled for this frame, ms. */
        val poseMs: Long,
        /** Raster edge in px; part of the identity on purpose. */
        val sizePx: Int
    )

    /** 32 frames at 128 px ARGB_8888 — loop cycles plus recent morphs. */
    private const val CACHE_MAX_BYTES = 2 shl 20

    /** Morphs start at a nonzero base so local time never touches t=0. */
    private const val MORPH_BASE_MS = 1000L

    private val frameCache = object : LruCache<FrameKey, Bitmap>(CACHE_MAX_BYTES) {
        override fun sizeOf(key: FrameKey, value: Bitmap): Int = value.byteCount
    }

    /**
     * Pose-clock time for loop frame [index] of [count]: an even sweep across
     * the state's own period, so frames N-1 and 0 are phase-adjacent and the
     * flipper wrap is continuous. States without a loop return a constant.
     */
    fun loopSampleMs(state: BotState, index: Int, count: Int): Long {
        val period = state.posePeriodMs
        if (period <= 0L) return 0L
        return period * index / count
    }

    /**
     * How many flipper children a morph into [target] needs at [intervalMs]
     * wall time per child. Capped so morph + loop stay well under Binder's
     * 1 MiB RemoteViews transaction ceiling.
     */
    fun morphFrameCount(target: BotState, intervalMs: Int): Int =
        ceil(target.morphSeconds * 1000f / intervalMs).toInt().coerceIn(2, 3)

    /** Returns a cached raster for [key], rendering it once on first request. */
    fun cachedFrame(key: FrameKey): Bitmap {
        frameCache.get(key)?.let { return it }
        val from = key.fromState
        val engine = BotEngine(from ?: key.state)
        val nowMs = if (from == null) {
            key.poseMs
        } else {
            engine.setState(key.state, nowMs = MORPH_BASE_MS)
            MORPH_BASE_MS + key.poseMs
        }
        val style = RenderStyle(
            eyeStyle = key.eyeStyle,
            palette = MascotPalette.fromBody(Color(key.bodyColor), Color(key.eyeColor)),
            life = false
        )
        val bitmap = rasterize(engine, nowMs, key.sizePx, style)
        frameCache.put(key, bitmap)
        return bitmap
    }

    /**
     * One engine frame as a square bitmap. When the native core is missing
     * ([BotEngine.nativeError]) the frame stays transparent: an empty widget
     * beats a crashing widget host.
     */
    private fun rasterize(engine: BotEngine, nowMs: Long, sizePx: Int, style: RenderStyle): Bitmap {
        val pixels = IntArray(sizePx * sizePx)
        if (!engine.render(nowMs, sizePx, pixels, style)) {
            android.util.Log.w("BotFrameRenderer", "Mascot core unavailable", BotEngine.nativeError)
        }
        // The core writes straight-alpha 0xAARRGGBB, which is what
        // Bitmap.createBitmap(int[]) takes (it premultiplies on the way in).
        return Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
    }
}
