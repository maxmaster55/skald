/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.LruCache
import androidx.compose.ui.graphics.toArgb
import com.maxmaster.materialmascot.config.MascotConfig
import com.maxmaster.materialmascot.engine.BotEngine
import com.maxmaster.materialmascot.engine.BotFrame
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.engine.EyeStyle
import kotlin.math.ceil
import kotlin.math.min

/**
 * Rasterizes the mascot engine off-screen so home-screen widgets can mirror
 * the user's in-app customizations (eye style, colors, expression) without a
 * Compose runtime. Same math as MaterialBot's Canvas drawing, expressed in
 * android.graphics.
 *
 * Widget frames come in two flavors, both built to tile forever:
 *
 *  - **Loop frames** sample the pose clock at `i·P/N` where `P` is the state's
 *    own animation period (see [BotState.posePeriodMs]), so the silhouette cycle
 *    wraps exactly at the flipper boundary. The engine's aperiodic life layers
 *    (saccades, glances, autonomous blinks, drift noise) are disabled via
 *    `reducedMotion`; the visible motion is the periodic pose cycle plus the
 *    widget's own blink cycle — both seamless.
 *  - **Morph frames** use the engine's real transition system: a fresh engine
 *    starts on the previous state and [BotEngine.setState] blends into the new
 *    one with its authored ease-out, masked by the entry blink when the target
 *    state declares `blinkIn`. They play once per expression change.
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
        /**
         * Eyelid openness baked into this frame: 1 = open, ~0.06 = shut.
         * Null lets the engine drive lids itself (morph entry blink).
         */
        val blink: Float?,
        val motion: Boolean,
        val energy: Float,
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
     * the state's own period (authored on [BotState.posePeriodMs], next to
     * the poseFn it describes), so frames N-1 and 0 are phase-adjacent and
     * the flipper wrap is continuous. Static states return a constant.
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
        val bitmap = if (key.fromState == null) {
            renderLoopFrame(key)
        } else {
            renderMorphFrame(key)
        }
        frameCache.put(key, bitmap)
        return bitmap
    }

    /** One seamless-loop frame: static life layers, periodic pose phase. */
    private fun renderLoopFrame(key: FrameKey): Bitmap {
        val engine = BotEngine(key.state)
        val frame = engine.sample(
            nowMs = key.poseMs,
            scalePx = key.sizePx * 0.72f,
            reducedMotion = true,
            energy = key.energy,
            eyeStyle = key.eyeStyle
        )
        return draw(key.sizePx, frame, key.bodyColor, key.eyeColor, key.blink)
    }

    /**
     * One transition frame: the engine blends [FrameKey.fromState] into
     * [FrameKey.state] with its authored easing while its own entry blink
     * masks the shape change (lids left engine-driven, [FrameKey.blink] null).
     */
    private fun renderMorphFrame(key: FrameKey): Bitmap {
        val engine = BotEngine(key.fromState!!)
        engine.setState(key.state, nowMs = MORPH_BASE_MS)
        val frame = engine.sample(
            nowMs = MORPH_BASE_MS + key.poseMs,
            scalePx = key.sizePx * 0.72f,
            reducedMotion = true,
            energy = key.energy,
            eyeStyle = key.eyeStyle
        )
        return draw(key.sizePx, frame, key.bodyColor, key.eyeColor, key.blink)
    }

    fun render(
        sizePx: Int,
        state: BotState,
        bodyColor: Int,
        eyeColor: Int,
        eyeStyle: EyeStyle,
        /** Optional eyelid openness: 1 = open, 0.06 = gently shut. */
        blinkScale: Float? = null,
        nowMs: Long = 1000L,
        motion: Boolean = true,
        energy: Float = 1f
    ): Bitmap {
        val engine = BotEngine(state)
        val frame = engine.sample(
            nowMs = nowMs,
            // BotEngine's authored radius is 100/158 of scalePx. Feeding it
            // the whole bitmap made the diameter 126% of the canvas, clipping
            // a circle into a rounded square. 72% leaves a real circular body
            // and transparent breathing room while keeping its eyes aligned.
            scalePx = sizePx * 0.72f,
            reducedMotion = !motion,
            energy = energy,
            eyeStyle = eyeStyle
        )
        return draw(sizePx, frame, bodyColor, eyeColor, blinkScale)
    }

    /** Paints one engine frame centered in a square transparent bitmap. */
    private fun draw(
        sizePx: Int,
        frame: BotFrame,
        bodyColor: Int,
        eyeColor: Int,
        blinkScale: Float?
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = bodyColor
        }
        val cx = sizePx / 2f
        val cy = sizePx / 2f

        // Body: closed Catmull-Rom spline through the silhouette points,
        // exactly like MaterialBot.drawBody.
        val points = frame.bodyPoints
        if (points.size >= 3) {
            val path = Path()
            val n = points.size
            path.moveTo(cx + points[0].x, cy + points[0].y)
            for (i in 0 until n) {
                val p0 = points[(i - 1 + n) % n]
                val p1 = points[i]
                val p2 = points[(i + 1) % n]
                val p3 = points[(i + 2) % n]
                path.cubicTo(
                    cx + p1.x + (p2.x - p0.x) / 6f, cy + p1.y + (p2.y - p0.y) / 6f,
                    cx + p2.x - (p3.x - p1.x) / 6f, cy + p2.y - (p3.y - p1.y) / 6f,
                    cx + p2.x, cy + p2.y
                )
            }
            path.close()
            canvas.drawPath(path, paint)
        }

        // Decor dots (thinking dots, burst sparkles, comet trail).
        for (dot in frame.dots) {
            paint.color = if (dot.onBody) eyeColor else bodyColor
            canvas.drawCircle(cx + dot.x, cy + dot.y, dot.r, paint)
        }

        // Decor rings (orbit/swirl): stroked circles around the body, still
        // authored in ball-radius units. Same 72% body scale the renderers
        // feed the engine, so rings track the silhouette.
        if (frame.arcs.isNotEmpty()) {
            val ballR = sizePx * 0.72f * BotEngine.RADIUS_FRACTION
            paint.style = Paint.Style.STROKE
            paint.color = bodyColor
            for (arc in frame.arcs) {
                paint.alpha = (arc.alpha.coerceIn(0f, 1f) * 255).toInt()
                paint.strokeWidth = arc.stroke * ballR
                canvas.drawCircle(
                    cx + arc.x * ballR,
                    cy + arc.y * ballR,
                    arc.r * ballR,
                    paint
                )
            }
            paint.style = Paint.Style.FILL
        }

        // Eyes: stadium rounded-rect under the pose's affine matrix, with the
        // optional manual blink squash on top.
        val src = Path()
        val dst = Path()
        val matrix = Matrix()
        val rect = RectF()
        for (eye in frame.eyes) {
            val corner = min(eye.wPx, eye.hPx) / 2f
            src.rewind()
            rect.set(0f, 0f, eye.wPx, eye.hPx)
            src.addRoundRect(rect, corner, corner, Path.Direction.CW)
            val k = blinkScale?.coerceIn(0.06f, 1f) ?: eye.blinkK
            matrix.reset()
            matrix.setValues(
                floatArrayOf(
                    eye.a, eye.c, eye.tx + cx,
                    eye.b * k, eye.d * k, eye.ty + cy,
                    0f, 0f, 1f
                )
            )
            src.transform(matrix, dst)
            paint.color = eyeColor
            canvas.drawPath(dst, paint)
        }
        return bitmap
    }

    /** Convenience wrapper from a MascotConfig (+blink flag) to a bitmap. */
    fun render(config: MascotConfig, sizePx: Int, blink: Boolean = false): Bitmap =
        render(
            sizePx = sizePx,
            state = config.state,
            bodyColor = config.color.toArgb(),
            eyeColor = config.eyeColor.toArgb(),
            eyeStyle = config.eyeStyle,
            blinkScale = if (blink) 0.08f else null
        )
}
