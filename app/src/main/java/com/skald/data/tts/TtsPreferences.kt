/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.skald.domain.tts.TtsEngineId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Application.ttsDataStore: DataStore<Preferences> by preferencesDataStore("tts")

/**
 * Narration preferences, kept in their own store rather than mixed into the
 * reader's so that voice settings survive independently of theme and layout.
 */
@Singleton
class TtsPreferences @Inject constructor(
    private val application: Application
) {

    private val store get() = application.ttsDataStore

    /**
     * Defaults to the device's own voice so playback works on first run with no
     * download. The settings screen points users to Piper for better quality
     * once they are ready to fetch a model.
     */
    val engineId: Flow<TtsEngineId> = store.data.map { prefs ->
        prefs[ENGINE]?.let { runCatching { TtsEngineId.valueOf(it) }.getOrNull() }
            ?: TtsEngineId.SYSTEM
    }

    val voiceId: Flow<Int> = store.data.map { it[VOICE] ?: 0 }

    val speed: Flow<Float> = store.data.map { it[SPEED] ?: 1.0f }

    val sleepTimerMinutes: Flow<Int> = store.data.map { it[SLEEP_TIMER] ?: 0 }

    /**
     * Whether to give each detected character their own voice. Off by default:
     * it only helps on a multi-speaker engine and some readers prefer a single
     * narrator.
     */
    val characterVoices: Flow<Boolean> = store.data.map { it[CHARACTER_VOICES] ?: false }

    /**
     * Whether to run the on-device LLM deep scan for more accurate speaker and
     * gender detection. Needs the model downloaded; off by default.
     */
    val deepCharacterScan: Flow<Boolean> = store.data.map { it[DEEP_SCAN] ?: false }

    suspend fun setEngine(id: TtsEngineId) = store.edit { prefs ->
        prefs[ENGINE] = id.name
        // Speaker indices mean different things to different models, so a
        // carried-over voice id would silently select the wrong narrator.
        prefs[VOICE] = 0
    }

    suspend fun setVoice(id: Int) = store.edit { it[VOICE] = id }

    suspend fun setSpeed(value: Float) = store.edit { it[SPEED] = value }

    suspend fun setSleepTimerMinutes(minutes: Int) = store.edit { it[SLEEP_TIMER] = minutes }

    suspend fun setCharacterVoices(enabled: Boolean) =
        store.edit { it[CHARACTER_VOICES] = enabled }

    suspend fun setDeepCharacterScan(enabled: Boolean) =
        store.edit { it[DEEP_SCAN] = enabled }

    private companion object {
        val ENGINE = stringPreferencesKey("engine")
        val VOICE = intPreferencesKey("voice")
        val SPEED = floatPreferencesKey("speed")
        val SLEEP_TIMER = intPreferencesKey("sleep_timer")
        val CHARACTER_VOICES = booleanPreferencesKey("character_voices")
        val DEEP_SCAN = booleanPreferencesKey("deep_character_scan")
    }
}
