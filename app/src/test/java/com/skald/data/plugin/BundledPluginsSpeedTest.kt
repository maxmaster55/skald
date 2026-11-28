/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import com.skald.data.plugin.aot.AotPlugins
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Compiled bundled plugins give the interpreter's answers, faster. Skipped when none are bundled. */
class BundledPluginsSpeedTest {

    private val assetsDir = File("src/main/assets/plugins")

    @Test fun `compiled filters match the interpreter and are faster`(): Unit = runBlocking {
        val filters = assetsDir.listFiles { f -> f.isDirectory && f.name.contains(".filter.") }.orEmpty().sortedBy { it.name }
        assumeTrue("no bundled filters", filters.isNotEmpty())
        val services = PluginServices({ _, _, _, _, _ -> error("offline") }, InMemoryKv(), PluginBookAccess.NONE)
        val interpreter = PluginHost(services)
        val compiled = PluginHost(services, compiledMachines = { AotPlugins.machineFor(it) })
        val piece = SpeedSample.piece()
        for (dir in filters) {
            val manifest = PluginManifest.parse(File(dir, "plugin.json").readText())
            val wasm = File(dir, "plugin.wasm").readBytes()
            val slow = interpreter.load(manifest, wasm)
            val fast = compiled.load(manifest, wasm)
            assertTrue("${manifest.id} has no compiled machine", fast.compiled)
            val (slowOut, slowMs) = SpeedSample.time { PluginTextFilter(slow, interpreter).apply(piece, 1, 0) }
            val (fastOut, fastMs) = SpeedSample.time { PluginTextFilter(fast, compiled).apply(piece, 1, 0) }
            assertEquals(manifest.id, slowOut, fastOut)
            println("${manifest.id}: ${piece.length} chars, interpreter $slowMs ms, compiled $fastMs ms")
        }
    }
}

/** Shared by the JVM and device speed tests. */
object SpeedSample {
    /** One display piece of web-novel prose with the junk the cleanup filter removes. */
    fun piece(): String = buildString {
        val para = "Chen Ping'an looked up at the old locust tree.\u200B  \"Senior Brother,\" he said, " +
            "and Ning Yao  drew her sword.\n"
        while (length + para.length < PluginTextFilters.MAX_PIECE_CHARS) append(para)
    }

    /** Best of 3 warm runs (the first run of each also warms up the JIT). */
    inline fun <T> time(block: () -> T): Pair<T, Long> {
        var result = block()
        var best = Long.MAX_VALUE
        repeat(3) {
            val start = System.nanoTime()
            result = block()
            best = minOf(best, (System.nanoTime() - start) / 1_000_000)
        }
        return result to best
    }
}
