/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.mascot

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.isActive

/**
 * "Shaken too hard" detector: accumulates dizziness from accelerometer spikes,
 * buzzes back lightly, and decays on its own so the bot sobers up in seconds.
 *
 * The level is a [mutableFloatStateOf] READ INSIDE draw-phase lambdas
 * (graphicsLayer), so the wobble never triggers recomposition — only redraws.
 */
class ShakeDizzyController(private val context: Context) : SensorEventListener {

    /** 0 = sober, 1 = very dizzy. Draw-phase observable. */
    val level = mutableFloatStateOf(0f)

    /** Frame phase for the wobble; advanced only while dizzy. */
    val phase = mutableFloatStateOf(0f)

    private var lastShakeAt = 0L

    private val vibrator: Vibrator? = run {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                ?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    /**
     * Accelerometer callback. A spike above [SHAKE_G_FORCE] counts as a shake;
     * events closer than [MIN_SHAKE_GAP_MS] are bounce, not intent.
     */
    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val (x, y, z) = event.values
        val force = abs(x + y + z - SensorManager.GRAVITY_EARTH)
        val now = System.currentTimeMillis()
        if (force < SHAKE_G_FORCE || now - lastShakeAt < MIN_SHAKE_GAP_MS) return
        lastShakeAt = now
        onShake((force - SHAKE_G_FORCE) / FORCE_RANGE)
    }

    /** One shake bump: escalate dizziness, buzz back with matching strength. */
    fun onShake(strength: Float) {
        level.floatValue = min(level.floatValue + 0.28f + strength * 0.3f, MAX_LEVEL)
        val amp = (MIN_BUZZ + (MAX_BUZZ - MIN_BUZZ) *
            min(level.floatValue, 1f)).toInt()
        vibrator?.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, BUZZ_MS), intArrayOf(0, amp), -1)
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    fun start() {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        (context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)
            ?.unregisterListener(this)
    }

    private companion object {
        /** Roughly a firm but everyday jerk of the phone (~0.3 g extra). */
        const val SHAKE_G_FORCE = 13f
        const val FORCE_RANGE = 9f
        const val MIN_SHAKE_GAP_MS = 110L
        const val MAX_LEVEL = 1.5f
        const val BUZZ_MS = 45L
        const val MIN_BUZZ = 35f
        const val MAX_BUZZ = 110f
    }
}

/** Provided at the activity root; null where the feature is not installed. */
val LocalShakeDizzy = staticCompositionLocalOf<ShakeDizzyController?> { null }

/**
 * Installs the sensor listener for the current lifecycle and drives both the
 * wobble clock and the sobering-up decay while anyone is actually dizzy.
 */
@Composable
fun ShakeDizzyEffect(controller: ShakeDizzyController) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> controller.start()
                Lifecycle.Event.ON_PAUSE -> controller.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); controller.stop() }
    }

    // The single clock for dizziness: advance the wobble phase AND decay the
    // level while it is up, then stop ticking entirely once sober.
    LaunchedEffect(Unit) {
        var last = 0L
        withFrameNanos { last = it }
        while (isActive) {
            withFrameNanos { now ->
                val dt = (now - last) / 1_000_000_000f
                last = now
                if (controller.level.floatValue > 0f) {
                    controller.phase.floatValue += dt * WOBBLE_HZ
                    // Sober up in roughly two and a half seconds of calm.
                    controller.level.floatValue =
                        (controller.level.floatValue - dt * SOBER_RATE).coerceAtLeast(0f)
                }
            }
        }
    }
}

/**
 * Wobble transform for a dizzy bot: a decaying roll plus a horizontal stagger.
 * Reads draw-phase state only, so it costs recomposition exactly zero.
 * Pass [enabled] = false to honour reduced-motion preferences.
 */
fun Modifier.dizzyWobble(controller: ShakeDizzyController?, enabled: Boolean = true): Modifier =
    composed {
        if (controller == null || !enabled) return@composed this
        val level by controller.level
        val phase by controller.phase
        graphicsLayer {
            val d = level
            if (d <= 0.01f) return@graphicsLayer
            val p = phase.toFloat()
            rotationZ = sin(p * 2f) * 14f * min(d, 1f)
            translationX = sin(p * 3.4f) * 7f * min(d, 1f)
        }
    }

private const val WOBBLE_HZ = 9f
private const val SOBER_RATE = 0.42f
