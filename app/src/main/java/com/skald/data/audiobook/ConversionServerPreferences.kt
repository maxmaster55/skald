/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Application.conversionServerDataStore: DataStore<Preferences> by
    preferencesDataStore("conversion_server")

/**
 * Local-vs-server choice for audiobook rendering, kept in its own store since
 * this is a connection/backend concern rather than the playback state
 * [AudiobookPreferences] holds.
 */
@Singleton
class ConversionServerPreferences @Inject constructor(
    private val application: Application
) {

    private val store get() = application.conversionServerDataStore

    /** Off by default: local, on-device synthesis is the app's whole premise. */
    val serverEnabled: Flow<Boolean> = store.data.map { it[SERVER_ENABLED] ?: false }

    suspend fun setServerEnabled(enabled: Boolean) = store.edit { it[SERVER_ENABLED] = enabled }

    val serverUrl: Flow<String> = store.data.map { it[SERVER_URL] ?: "" }

    suspend fun setServerUrl(url: String) = store.edit { it[SERVER_URL] = url.trim() }

    val serverApiKey: Flow<String> = store.data.map { it[SERVER_API_KEY] ?: "" }

    suspend fun setServerApiKey(key: String) = store.edit { it[SERVER_API_KEY] = key.trim() }

    /**
     * False (default) renders chapter-by-chapter against the server's job,
     * respecting the same buffer-ahead-of-playback pacing local generation
     * uses. True submits every chapter in one job up front.
     */
    val serverWholeBookMode: Flow<Boolean> = store.data.map { it[SERVER_WHOLE_BOOK] ?: false }

    suspend fun setServerWholeBookMode(enabled: Boolean) =
        store.edit { it[SERVER_WHOLE_BOOK] = enabled }

    private companion object {
        val SERVER_ENABLED = booleanPreferencesKey("server_enabled")
        val SERVER_URL = stringPreferencesKey("server_url")
        val SERVER_API_KEY = stringPreferencesKey("server_api_key")
        val SERVER_WHOLE_BOOK = booleanPreferencesKey("server_whole_book_mode")
    }
}
