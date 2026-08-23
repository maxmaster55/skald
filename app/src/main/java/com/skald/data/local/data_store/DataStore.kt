/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.local.data_store

import androidx.datastore.preferences.core.Preferences

interface DataStore {
    suspend fun <T> getNullableData(key: Preferences.Key<T>): T?
    suspend fun <T> putData(key: Preferences.Key<T>, value: T)

    /**
     * One consistent snapshot of every stored preference. Readers that need
     * many keys at once (widget look resolution) use this instead of paying a
     * full file read per key.
     */
    suspend fun snapshot(): Preferences?
}