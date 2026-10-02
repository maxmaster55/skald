/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.settings.model

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

@Stable
class Setting<T, P>(
    val key: Preferences.Key<P>,
    private val default: T,
    private val setSetting: (P) -> Unit,
    private val serialize: (T) -> P,
    private val deserialize: (P) -> T,
    /**
     * Persistence used only when seeding the default on first launch
     * ([init] with a missing value). Null falls back to [setSetting], which
     * carries the user-facing side effects (widget/icon refresh); seeding
     * defaults must stay silent so a fresh install doesn't flip launcher
     * icons or push widgets before the user touches anything.
     */
    private val initSetting: ((P) -> Unit)? = null
) {
    private val _value = MutableStateFlow<T>(default)
    val value: T
        @Composable get() = _value.collectAsStateWithLifecycle().value
    val lastValue: T
        get() = _value.value

    fun update(value: T) {
        _value.update { value }
        setSetting(serialize(value))
    }

    fun init(value: P?) {
        if (value == null) {
            (initSetting ?: setSetting)(serialize(default))
            return
        }
        // A stale stored value (e.g. an enum constant renamed in an update)
        // must not crash startup: keep the in-memory default and leave the
        // stored value untouched.
        val parsed = try {
            deserialize(value)
        } catch (e: Exception) {
            return
        }
        _value.update { parsed }
    }
}