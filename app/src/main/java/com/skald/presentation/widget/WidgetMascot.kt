/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.widget

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.maxmaster.materialmascot.engine.BotState
import com.maxmaster.materialmascot.engine.EyeStyle
import com.skald.data.local.data_store.DataStore
import com.skald.presentation.mascot.storedBotState

/**
 * Reads the user's mascot customizations straight from DataStore (the same
 * keys SettingsManager owns) so widgets and the living icon can mirror them
 * from outside the compose tree.
 */
object WidgetMascot {

    val KEY_ENABLED = booleanPreferencesKey("mascot_enabled")
    val KEY_EYE = stringPreferencesKey("mascot_eye_style")
    val KEY_COLOR = stringPreferencesKey("mascot_color")
    val KEY_EXPRESSION = stringPreferencesKey("mascot_expression")
    val KEY_SHAPE = stringPreferencesKey("mascot_shape")
    val KEY_MOTION = booleanPreferencesKey("mascot_motion")
    val KEY_INTENSITY = stringPreferencesKey("mascot_motion_intensity")
    val KEY_REACT_TO_STATUS = booleanPreferencesKey("mascot_react_to_status")

    val settingNames = setOf(
        KEY_ENABLED.name,
        KEY_EYE.name,
        KEY_COLOR.name,
        KEY_EXPRESSION.name,
        KEY_SHAPE.name,
        KEY_MOTION.name,
        KEY_INTENSITY.name,
        KEY_REACT_TO_STATUS.name
    )

    data class Look(
        /** resting pose (honors the shape picker, falls back to expression) */
        val state: BotState,
        val bodyColor: Int,
        val eyeColor: Int,
        val eyeStyle: EyeStyle,
        val enabled: Boolean,
        val motion: Boolean,
        val energy: Float,
        val reactToStatus: Boolean
    )

    suspend fun resolve(dataStore: DataStore, isNight: Boolean = false): Look {
        // One file read for all keys: the previous per-key getNullableData
        // calls each re-collected the whole preferences flow (8 reads per
        // refresh, on every setting change and status-bus tick).
        val prefs = runCatching { dataStore.snapshot() }.getOrNull()

        fun <T : Any> read(key: Preferences.Key<T>): T? {
            @Suppress("UNCHECKED_CAST")
            return prefs?.get(key) as? T
        }

        val eyeStyle = runCatching {
            EyeStyle.valueOf(read(KEY_EYE) ?: "CLASSIC")
        }.getOrDefault(EyeStyle.CLASSIC)

        // Keep these values in lockstep with MascotColorOption.colorFor.
        // THEME cannot access Compose's animated ColorScheme from a receiver,
        // so its stable brand-primary fallback is used until the next update.
        // Dark bodies vanish on the dark wallpapers common in night mode, so
        // they fall back to the icon's paper pairing there to keep frames
        // visible; the mid-tone colorways read on either background.
        val paperBody = 0xFFF1EFE9.toInt()
        val body = when (read(KEY_COLOR)?.uppercase()) {
            "AUTO" -> if (isNight) paperBody else 0xFF0A0A0C.toInt()
            "MINT" -> 0xFF2F8F83.toInt()
            "SUNSET" -> 0xFFC66A3D.toInt()
            "LAVENDER" -> 0xFF8064B8.toInt()
            else -> if (isNight) paperBody else 0xFF42618A.toInt()
        }
        val eyes = if (android.graphics.Color.luminance(body) < 0.5) {
            0xFFFFFFFF.toInt()
        } else {
            0xFF0A0A0C.toInt()
        }

        val shapeState = when (read(KEY_SHAPE)?.uppercase()) {
            "EGG" -> BotState.Egg
            "HEXAGON" -> BotState.Hexagon
            "PLAY" -> BotState.Play
            "BURST" -> BotState.Burst
            "COMET" -> BotState.Comet
            else -> null
        }
        val state = shapeState
            ?: read(KEY_EXPRESSION)?.let { runCatching { storedBotState(it) }.getOrNull() }
            ?: BotState.Idle

        val energy = when (read(KEY_INTENSITY)?.uppercase()) {
            "CALM" -> 1f
            "WILD" -> 2.4f
            else -> 1.9f
        }

        return Look(
            state = state,
            bodyColor = body,
            eyeColor = eyes,
            eyeStyle = eyeStyle,
            enabled = read(KEY_ENABLED) ?: true,
            motion = read(KEY_MOTION) ?: true,
            energy = energy,
            reactToStatus = read(KEY_REACT_TO_STATUS) ?: true
        )
    }
}
