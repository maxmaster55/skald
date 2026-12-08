/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.data_store

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.firstOrNull
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

internal val Context.appDataStore by preferencesDataStore("data_store")

class DataStoreImpl @Inject constructor(context: Application) : DataStore {
    private val dataStore = context.appDataStore

    override suspend fun <T> getNullableData(key: Preferences.Key<T>): T? {
        return try {
            dataStore.data.firstOrNull()?.get(key)
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun snapshot(): Preferences? {
        return try {
            dataStore.data.firstOrNull()
        } catch (cancelled: CancellationException) {
            // Widget pushes and BotIconWorker call this from cancellable jobs;
            // swallowing cancellation here lets their side effects run on.
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun <T> putData(key: Preferences.Key<T>, value: T) {
        dataStore.edit { preferences ->
            preferences[key] = value
        }
    }
}