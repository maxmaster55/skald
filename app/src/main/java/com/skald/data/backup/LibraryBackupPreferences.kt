/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.backup

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.skald.data.audiobook.audiobookDataStore
import com.skald.data.local.data_store.appDataStore
import com.skald.data.tts.TtsPreferences
import com.skald.data.tts.ttsDataStore
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryBackupPreferences @Inject constructor(private val application: Application) {

    private val stores: Map<String, DataStore<Preferences>>
        get() = mapOf(
            "data_store" to application.appDataStore,
            "tts" to application.ttsDataStore,
            "audiobook" to application.audiobookDataStore
        )

    // Tuned to this phone's hardware; another phone must find its own values.
    private val deviceLocalKeys: Map<String, Set<String>> = mapOf(
        "tts" to setOf(
            TtsPreferences.VULKAN_ISOLATE_FAILED.name,
            TtsPreferences.GPU_ACCELERATION.name,
            TtsPreferences.TTS_THREAD_COUNT.name
        )
    )

    suspend fun snapshot(): Map<String, Map<String, PreferenceValue>> =
        stores.mapValues { (name, store) ->
            val local = deviceLocalKeys[name].orEmpty()
            store.data.first().asMap()
                .filterKeys { it.name !in local }
                .entries.associate { (key, value) -> key.name to value.toPreferenceValue(name, key.name) }
        }

    /** Replaces each store's carried keys; device-local keys keep this phone's values. */
    suspend fun replaceAll(preferences: Map<String, Map<String, PreferenceValue>>) {
        preferences.forEach { (name, values) ->
            val local = deviceLocalKeys[name].orEmpty()
            val store = stores.getValue(name)
            store.edit { current ->
                current.asMap().keys.filter { it.name !in local }.forEach { current.remove(it) }
                values.filterKeys { it !in local }.forEach { (key, value) -> current.put(key, value) }
            }
        }
    }

    private fun Any.toPreferenceValue(store: String, key: String): PreferenceValue = when (this) {
        is Boolean -> PreferenceValue.BooleanValue(this)
        is Int -> PreferenceValue.IntValue(this)
        is Long -> PreferenceValue.LongValue(this)
        is Float -> PreferenceValue.FloatValue(this)
        is Double -> PreferenceValue.DoubleValue(this)
        is String -> PreferenceValue.StringValue(this)
        is Set<*> -> PreferenceValue.StringSetValue(map { it as String }.toSet())
        else -> throw LibraryBackupException("Setting $store/$key has a type the backup does not carry.")
    }

    private fun MutablePreferences.put(key: String, value: PreferenceValue) = when (value) {
        is PreferenceValue.BooleanValue -> set(booleanPreferencesKey(key), value.value)
        is PreferenceValue.IntValue -> set(intPreferencesKey(key), value.value)
        is PreferenceValue.LongValue -> set(longPreferencesKey(key), value.value)
        is PreferenceValue.FloatValue -> set(floatPreferencesKey(key), value.value)
        is PreferenceValue.DoubleValue -> set(doublePreferencesKey(key), value.value)
        is PreferenceValue.StringValue -> set(stringPreferencesKey(key), value.value)
        is PreferenceValue.StringSetValue -> set(stringSetPreferencesKey(key), value.value)
    }
}
