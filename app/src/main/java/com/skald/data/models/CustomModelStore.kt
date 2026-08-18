/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.models

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.skald.core.log.logE
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Application.modelDataStore: DataStore<Preferences> by preferencesDataStore("llm_models")

/**
 * The models the user added from the Hub.
 *
 * Its own store rather than a column in the narration preferences: this is a
 * list that grows, and it has nothing to do with voices. Stored as JSON because
 * a handful of model descriptors is not worth a table and a migration.
 */
@Singleton
class CustomModelStore @Inject constructor(
    private val application: Application
) {

    private val json = Json { ignoreUnknownKeys = true }

    val models: Flow<List<LlmModel>> = application.modelDataStore.data.map { prefs ->
        decode(prefs[MODELS])
    }

    suspend fun add(model: LlmModel) = application.modelDataStore.edit { prefs ->
        val existing = decode(prefs[MODELS]).filterNot { it.id == model.id }
        prefs[MODELS] = json.encodeToString(existing + model.copy(userAdded = true))
    }

    suspend fun remove(id: String) = application.modelDataStore.edit { prefs ->
        prefs[MODELS] = json.encodeToString(decode(prefs[MODELS]).filterNot { it.id == id })
    }

    suspend fun find(id: String): LlmModel? = models.first().firstOrNull { it.id == id }

    /** A corrupt blob must not brick model selection; fall back to nothing. */
    private fun decode(raw: String?): List<LlmModel> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<LlmModel>>(raw) }
            .onFailure { logE("CustomModelStore", "unreadable model list: ${it.message}") }
            .getOrDefault(emptyList())
    }

    private companion object {
        val MODELS = stringPreferencesKey("custom_models")
    }
}
