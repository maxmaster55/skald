/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.source

import android.content.Context
import android.content.SharedPreferences

/**
 * API credentials for sources whose endpoints need a third-party client's app
 * key. Skald does not ship those keys: the user enters them under
 * Settings > Browse > Sources, and until they do the source stays disabled.
 */
object SourceKeys {
    const val NOVELCOOL_APP_ID = "novelcool_app_id"
    const val NOVELCOOL_SECRET = "novelcool_secret"
    const val RULATE_KEY = "rulate_key"

    private var prefs: SharedPreferences? = null
    private val memory = mutableMapOf<String, String>()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("source_keys", Context.MODE_PRIVATE)
    }

    fun get(name: String): String =
        (prefs?.getString(name, null) ?: memory[name]).orEmpty().trim()

    fun set(name: String, value: String) {
        val p = prefs
        if (p == null) memory[name] = value else p.edit().putString(name, value).apply()
    }

    /** The key, or a failure that names the setting to fill in. */
    fun require(name: String, source: String): String =
        get(name).ifEmpty { throw MissingSourceKeyException(source) }
}

class MissingSourceKeyException(source: String) :
    IllegalStateException("$source is disabled: set its API key in Settings > Browse > Sources")
