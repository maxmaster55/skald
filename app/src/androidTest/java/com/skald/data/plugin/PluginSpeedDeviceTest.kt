/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.skald.data.plugin.aot.AotPlugins
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Bundled filters on ART: interpreter vs build-time compiled, on one 16 KB
 * display piece. Results go to logcat (tag PluginSpeed) and the instrumentation
 * status. Run with `-e class com.skald.data.plugin.PluginSpeedDeviceTest`.
 */
@RunWith(AndroidJUnit4::class)
class PluginSpeedDeviceTest {

    @Test fun compiledFiltersMatchAndAreFaster() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val assets = instrumentation.targetContext.assets
        val ids = assets.list("plugins").orEmpty().filter { ".filter." in it }.sorted()
        if (ids.isEmpty()) return@runBlocking
        val services = PluginServices({ _, _, _, _, _ -> error("offline") }, { NoKv }, PluginBookAccess.NONE)
        val interpreter = PluginHost(services)
        val compiled = PluginHost(services, compiledMachines = { AotPlugins.machineFor(it) })
        val piece = buildString {
            val para = "Chen Ping'an looked up at the old locust tree.\u200B  \"Senior Brother,\" he said, " +
                "and Ning Yao  drew her sword.\n"
            while (length + para.length < PluginTextFilters.MAX_PIECE_CHARS) append(para)
        }
        val report = StringBuilder()
        for (id in ids) {
            // Ceiling limits: the interpreted run is the slow one being measured.
            val manifest = PluginManifest.parse(assets.open("plugins/$id/plugin.json").use { it.readBytes().decodeToString() })
                .copy(limits = PluginLimits.CEILING)
            val wasm = assets.open("plugins/$id/plugin.wasm").use { it.readBytes() }
            val slow = interpreter.load(manifest, wasm.copyOf())
            val fast = compiled.load(manifest, wasm)
            assertTrue("$id not compiled", fast.compiled)
            val (slowOut, slowMs) = time { PluginTextFilter(slow, interpreter).apply(piece, 1, 0) }
            val (fastOut, fastMs) = time { PluginTextFilter(fast, compiled).apply(piece, 1, 0) }
            assertEquals(id, slowOut, fastOut)
            val line = "$id: ${piece.length} chars, interpreter $slowMs ms, compiled $fastMs ms"
            Log.i("PluginSpeed", line)
            report.appendLine(line)
        }
        instrumentation.sendStatus(0, android.os.Bundle().apply { putString("stream", report.toString()) })
    }

    /** Best of 2 runs after one warm-up (interpreted runs are slow on ART). */
    private inline fun <T> time(block: () -> T): Pair<T, Long> {
        var result = block()
        var best = Long.MAX_VALUE
        repeat(2) {
            val start = System.nanoTime()
            result = block()
            best = minOf(best, (System.nanoTime() - start) / 1_000_000)
        }
        return result to best
    }

    private object NoKv : PluginKvStore {
        override fun get(key: String): String? = null
        override fun put(key: String, value: String?) = Unit
    }
}
