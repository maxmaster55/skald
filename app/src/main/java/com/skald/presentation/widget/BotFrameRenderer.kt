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
import androidx.compose.ui.graphics.toArgb
import com.maxmaster.materialmascot.config.MascotConfig
import com.maxmaster.materialmascot.engine.BotEngine
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.engine.EyeStyle
import kotlin.math.min

/**
 * Rasterizes the mascot engine off-screen so home-screen widgets can mirror
 * the user's in-app customizations (eye style, colors, expression) without a
 * Compose runtime. Same math as MaterialBot's Canvas drawing, expressed in
 * android.graphics.
 */
object BotFrameRenderer {

    fun render(
        sizePx: Int,
        state: BotState,
        bodyColor: Int,
        eyeColor: Int,
        eyeStyle: EyeStyle,
        /** true = eyes squashed shut (the blink frame of the flipper) */
        blink: Boolean = false
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val engine = BotEngine(state)
        val frame = engine.sample(
            nowMs = 1000L,
            scalePx = sizePx.toFloat(),
            reducedMotion = true,
            eyeStyle = eyeStyle
        )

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
            val k = if (blink) 0.08f else eye.blinkK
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
            blink = blink
        )
}
