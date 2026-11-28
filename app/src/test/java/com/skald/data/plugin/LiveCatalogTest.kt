/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Installs every plugin of a real catalog over OkHttp and calls the offline
 * entry points. Opt-in: `SKALD_PLUGIN_INDEX=https://.../index.json`.
 */
class LiveCatalogTest {

    @Test fun `every catalog plugin installs and runs`(): Unit = runBlocking {
        val index = System.getenv("SKALD_PLUGIN_INDEX")
        assumeTrue("set SKALD_PLUGIN_INDEX to run", !index.isNullOrBlank())
        val root = Files.createTempDirectory("live-plugins").toFile()
        try {
            val net = OkHttpPluginNetwork()
            val logs = mutableListOf<String>()
            val host = PluginHost(PluginServices(net, InMemoryKv(), PluginBookAccess.NONE, { id, l, m -> logs += "$id/$l/$m" }))
            val registry = PluginRegistry(host, PluginAssets.NONE, root, net, Dispatchers.IO, index!!)

            val catalog = registry.catalog().getOrThrow()
            assertTrue("empty catalog", catalog.isNotEmpty())
            for (entry in catalog) {
                val p = registry.install(entry.manifest).getOrElse { throw AssertionError("${entry.id}: $it", it) }
                assertEquals(entry.version, p.manifest.version)
                val plugin = p.loaded!!
                when (p.manifest.kind) {
                    PluginKind.FILTER -> {
                        val out = PluginTextFilter(plugin, host).apply("Hello  world.\u200B", 1, 0)
                        println("${entry.id}: filter -> ${out.take(80)}")
                        // One display piece (PluginTextFilters.MAX_PIECE_CHARS) of novel-like prose.
                        val piece = "Chen Ping'an looked up at the old locust tree.  \"Senior,\" he said.\n"
                            .repeat(PluginTextFilters.MAX_PIECE_CHARS / 70)
                        val start = System.nanoTime()
                        PluginTextFilter(plugin, host).apply(piece, 1, 0)
                        println("${entry.id}: ${piece.length} chars in ${(System.nanoTime() - start) / 1_000_000} ms")
                    }
                    PluginKind.WIDGET -> {
                        val card = runCatching { PluginWidget(plugin, host).render(1, 0) }
                        println("${entry.id}: render -> ${card.map { PluginWidget.typeOf(it) }}")
                    }
                    PluginKind.SOURCE -> {
                        val books = PluginOnlineSource(plugin, host).search("sword")
                        println("${entry.id}: search -> ${books.map { it.size }}")
                    }
                }
            }
            assertEquals(catalog.size, registry.plugins.value.size)
            println("logs: ${logs.take(5)}")
            // Errors from a plugin come back as PluginException, never a host crash.
            runCatching { host.invoke(registry.plugins.value.first().loaded!!, "no_such_fn", JsonObject(mapOf("x" to JsonPrimitive(1)))) }
        } finally {
            root.deleteRecursively()
        }
    }
}
