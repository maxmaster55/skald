/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.widget

import androidx.datastore.preferences.core.Preferences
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

    val KEY_EYE = stringPreferencesKey("mascot_eye_style")
    private val KEY_COLOR = stringPreferencesKey("mascot_color")
    val KEY_EXPRESSION = stringPreferencesKey("mascot_expression")
    private val KEY_SHAPE = stringPreferencesKey("mascot_shape")

    data class Look(
        /** resting pose (honors the shape picker, falls back to expression) */
        val state: BotState,
        val bodyColor: Int,
        val eyeColor: Int,
        val eyeStyle: EyeStyle
    )

    suspend fun resolve(dataStore: DataStore): Look {
        suspend fun <T : Any> read(key: Preferences.Key<T>): T? =
            runCatching { dataStore.getNullableData(key) }.getOrNull()

        val eyeStyle = runCatching {
            EyeStyle.valueOf(read(KEY_EYE) ?: "CLASSIC")
        }.getOrDefault(EyeStyle.CLASSIC)

        // Theme-following colors can't be resolved outside composition; the
        // icon's ink-on-paper pairing stands in for widgets.
        val (body, eyes) = when (read(KEY_COLOR)) {
            "PAPER" -> 0xFFF1EFE9.toInt() to 0xFF0A0A0C.toInt()
            "INK" -> 0xFF0A0A0C.toInt() to 0xFFF1EFE9.toInt()
            else -> 0xFF17171B.toInt() to 0xFFFFFFFF.toInt()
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

        return Look(state, body, eyes, eyeStyle)
    }
}
