/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import com.dylibso.chicory.compiler.MachineFactoryCompiler
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The compiled-machine path: same answers, a time limit without fuel, a clean thread afterwards. */
class CompiledPluginTest {

    private val modules = listOf(WatPlugins.echo, WatPlugins.spin, WatPlugins.trap)
    private val compiledShas = modules.map { PluginHost.sha256Hex(it) }.toSet()

    // The runtime compiler stands in for the build-time one (which needs bundled plugins).
    private val host = PluginHost(
        PluginServices({ _, _, _, _, _ -> error("no http") }, InMemoryKv(), PluginBookAccess.NONE),
        compiledMachines = { sha ->
            if (sha in compiledShas) java.util.function.Function { instance -> MachineFactoryCompiler.compile(instance) } else null
        }
    )

    private fun manifest(limits: PluginLimits? = null) =
        PluginManifest(id = "aot.test", name = "AOT", version = "1.0.0", kind = PluginKind.FILTER, limits = limits)

    @Test fun `compiled echo round-trips`() {
        val plugin = host.load(manifest(), WatPlugins.echo)
        assertTrue(plugin.compiled)
        val out = runBlocking { host.invoke(plugin, "filter", JsonObject(mapOf("text" to JsonPrimitive("hi")))) }
        assertEquals("hi", out.jsonObject["args"]!!.jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test fun `compiled loop stops at the time limit and leaves the thread clean`() {
        val plugin = host.load(manifest(PluginLimits(timeoutMs = 300)), WatPlugins.spin)
        val start = System.nanoTime()
        try {
            host.invokeBlocking(plugin, "filter", JsonObject(emptyMap()))
            fail("loop returned")
        } catch (_: PluginException.Timeout) {
        }
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $ms ms", ms in 250..3_000)
        assertFalse("interrupt flag leaked", Thread.currentThread().isInterrupted)
        // The watchdog of a finished call never fires later.
        host.invokeBlocking(host.load(manifest(PluginLimits(timeoutMs = 50)), WatPlugins.echo), "filter", JsonObject(emptyMap()))
        Thread.sleep(150)
        assertFalse(Thread.interrupted())
    }

    @Test fun `compiled trap is a Trap`() {
        try {
            host.invokeBlocking(host.load(manifest(), WatPlugins.trap), "filter", JsonObject(emptyMap()))
            fail("no trap")
        } catch (_: PluginException.Trap) {
        }
    }

    @Test fun `a module without a compiled machine is interpreted`() {
        assertFalse(host.load(manifest(), WatPlugins.logger(1)).compiled)
    }
}
