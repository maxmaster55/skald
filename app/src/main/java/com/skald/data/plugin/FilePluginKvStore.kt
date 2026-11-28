/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Per-plugin key/value store: one JSON file per plugin under [root], written
 * atomically, capped at [PluginAbi.MAX_KV_TOTAL_BYTES]. Kept outside the
 * plugin's install directory so updates keep its data.
 */
class FilePluginKvStore(private val root: File) : PluginKvStoreFactory {

    private val stores = ConcurrentHashMap<String, Store>()

    override fun forPlugin(pluginId: String): PluginKvStore =
        stores.computeIfAbsent(pluginId) { Store(File(root, "$it.json")) }

    /** Drops a plugin's data (on uninstall). */
    fun clear(pluginId: String) {
        stores.remove(pluginId)
        File(root, "$pluginId.json").delete()
    }

    private class Store(private val file: File) : PluginKvStore {
        private val map: MutableMap<String, String> by lazy {
            runCatching { Json.decodeFromString(SERIALIZER, file.readText()).toMutableMap() }
                .getOrDefault(mutableMapOf())
        }

        @Synchronized override fun get(key: String): String? = map[key]

        @Synchronized override fun put(key: String, value: String?) {
            val next = map.toMutableMap().apply { if (value == null) remove(key) else put(key, value) }
            val text = Json.encodeToString(SERIALIZER, next)
            check(text.encodeToByteArray().size <= PluginAbi.MAX_KV_TOTAL_BYTES) { "plugin storage is full (${PluginAbi.MAX_KV_TOTAL_BYTES} bytes)" }
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(text)
            check(tmp.renameTo(file)) { "cannot write plugin storage" }
            map.clear()
            map.putAll(next)
        }

        private companion object {
            val SERIALIZER = MapSerializer(String.serializer(), String.serializer())
        }
    }
}
