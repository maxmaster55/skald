/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginRegistryTest {

    private val root: File = Files.createTempDirectory("plugins").toFile()
    private val web = mutableMapOf<String, ByteArray>()
    private val fetcher = PluginFetcher { url, max ->
        val bytes = web[url] ?: throw IOException("404 $url")
        if (bytes.size > max) throw IOException("too big")
        bytes
    }
    private val host = PluginHost(PluginServices({ _, _, _, _, _ -> error("no http") }, InMemoryKv(), PluginBookAccess.NONE))
    private val bundledWasm = WatPlugins.constant("""{"ok":"bundled"}""")
    private val assets = object : PluginAssets {
        override fun ids() = listOf("dev.test.upper")
        override fun read(id: String, file: String) = when (file) {
            "plugin.json" -> manifestJson("dev.test.upper", "0.9.0", null, "plugin.wasm").encodeToByteArray()
            "plugin.wasm" -> bundledWasm
            else -> null
        }
    }
    private val registry = PluginRegistry(host, assets, root, fetcher, Dispatchers.Unconfined)

    @After fun cleanup() { root.deleteRecursively() }

    private fun manifestJson(id: String, version: String, sha: String?, wasm: String) =
        """{"id":"$id","name":"Upper","version":"$version","kind":"filter","wasm":"$wasm"${sha?.let { ""","sha256":"$it"""" } ?: ""}}"""

    private fun publish(version: String, wasm: ByteArray, sha: String = PluginHost.sha256Hex(wasm), id: String = "dev.test.upper") {
        web["https://plugins.example/upper/plugin.json"] = manifestJson(id, version, sha, "bin/upper-$version.wasm").encodeToByteArray()
        web["https://plugins.example/upper/bin/upper-$version.wasm"] = wasm
    }

    private val url = "https://plugins.example/upper/plugin.json"

    private fun answer(p: InstalledPlugin) = runBlocking { host.invoke(p.loaded!!, "filter") }

    @Test fun `bundled plugins load and installs override them`() = runBlocking {
        registry.refresh()
        val bundled = registry.get("dev.test.upper")!!
        assertEquals(PluginOrigin.BUNDLED, bundled.origin)
        assertEquals(JsonPrimitive("bundled"), answer(bundled))

        publish("1.0.0", WatPlugins.constant("""{"ok":"v1"}"""))
        val installed = registry.install(url).getOrThrow()
        assertEquals(PluginOrigin.INSTALLED, installed.origin)
        assertEquals("1.0.0", installed.manifest.version)
        assertEquals(url, installed.sourceUrl)
        assertEquals(JsonPrimitive("v1"), answer(installed))
        assertEquals(1, registry.plugins.value.size)

        registry.uninstall("dev.test.upper").getOrThrow()
        assertEquals(PluginOrigin.BUNDLED, registry.get("dev.test.upper")!!.origin)
        registry.restore("dev.test.upper").getOrThrow() // undo: the installed copy comes back
        assertEquals(PluginOrigin.INSTALLED, registry.get("dev.test.upper")!!.origin)
        assertEquals(JsonPrimitive("v1"), answer(registry.get("dev.test.upper")!!))

        registry.uninstall("dev.test.upper").getOrThrow()
        registry.uninstall("dev.test.upper").getOrThrow() // bundled: hidden, and stays hidden after a restart
        assertNull(registry.get("dev.test.upper"))
        PluginRegistry(host, assets, root, fetcher, Dispatchers.Unconfined).also { it.refresh() }
            .let { assertNull(it.get("dev.test.upper")) }
        registry.restore("dev.test.upper").getOrThrow()
        assertEquals(PluginOrigin.INSTALLED, registry.get("dev.test.upper")!!.origin)
    }

    @Test fun `sha256 mismatch installs nothing`() = runBlocking {
        publish("1.0.0", WatPlugins.echo, sha = "0".repeat(64))
        val r = registry.install(url)
        assertTrue(r.exceptionOrNull() is PluginException.Install)
        assertFalse(File(root, "dev.test.upper").exists())
        assertTrue(root.list()!!.isEmpty())
    }

    @Test fun `url installs need https and a sha256`() = runBlocking {
        web["https://plugins.example/nosha.json"] = manifestJson("dev.test.nosha", "1.0.0", null, "x.wasm").encodeToByteArray()
        assertTrue(registry.install("https://plugins.example/nosha.json").exceptionOrNull() is PluginException.InvalidManifest)
        assertTrue(registry.install("http://plugins.example/upper/plugin.json").exceptionOrNull() is PluginException.Install)
    }

    @Test fun `a module that breaks the sandbox rules is refused before disk`() = runBlocking {
        publish("1.0.0", WatPlugins.proxy("http_get", """{"url":"https://x.com"}"""))
        assertTrue(registry.install(url).exceptionOrNull() is PluginException.Link)
        assertNull(registry.get("dev.test.upper"))
    }

    @Test fun `update installs only newer versions`() = runBlocking {
        publish("1.0.0", WatPlugins.constant("""{"ok":"v1"}"""))
        registry.install(url).getOrThrow()
        assertNull(registry.checkUpdate("dev.test.upper").getOrThrow())

        publish("1.1.0", WatPlugins.constant("""{"ok":"v2"}"""))
        assertEquals("1.1.0", registry.checkUpdate("dev.test.upper").getOrThrow()!!.version)
        val updated = registry.update("dev.test.upper").getOrThrow()
        assertEquals("1.1.0", updated.manifest.version)
        assertEquals(JsonPrimitive("v2"), answer(updated))

        publish("2.0.0", WatPlugins.echo, id = "dev.other")
        assertTrue(registry.checkUpdate("dev.test.upper").isFailure)
        assertEquals("1.1.0", registry.get("dev.test.upper")!!.manifest.version)
    }

    @Test fun `catalog lists plugins and updates bundled ones`() = runBlocking {
        web["https://plugins.example/index.json"] = """{"abi":1,"plugins":[
            {"id":"dev.test.upper","name":"Upper","version":"1.0.0","kind":"filter","manifest":"upper/plugin.json"},
            {"id":"dev.test.future","name":"F","version":"1.0.0","kind":"teleporter","manifest":"f/plugin.json"}]}""".encodeToByteArray()
        publish("1.0.0", WatPlugins.constant("""{"ok":"v1"}"""))
        val reg = PluginRegistry(host, assets, root, fetcher, Dispatchers.Unconfined, "https://plugins.example/index.json")
        reg.refresh()

        val catalog = reg.catalog().getOrThrow()
        assertEquals(listOf("dev.test.upper"), catalog.map { it.id }) // unknown kind skipped
        assertEquals(url, catalog[0].manifest)
        assertEquals(setOf("dev.test.upper"), reg.availableUpdates().getOrThrow().keys)

        val updated = reg.update("dev.test.upper").getOrThrow()
        assertEquals(PluginOrigin.INSTALLED, updated.origin)
        assertEquals("1.0.0", updated.manifest.version)
        assertEquals(url, updated.sourceUrl)
        assertTrue(reg.availableUpdates().getOrThrow().isEmpty())
        assertEquals(PluginRegistry.DEFAULT_CATALOG_URL, registry.catalogUrl)
    }

    @Test fun `enabled state and sources survive a restart`() = runBlocking {
        publish("1.0.0", WatPlugins.echo)
        registry.install(url).getOrThrow()
        registry.setEnabled("dev.test.upper", false)
        assertTrue(registry.usable(PluginKind.FILTER).isEmpty())

        val again = PluginRegistry(host, PluginAssets.NONE, root, fetcher, Dispatchers.Unconfined)
        again.refresh()
        val p = again.get("dev.test.upper")!!
        assertFalse(p.enabled)
        assertEquals(url, p.sourceUrl)
        again.setEnabled("dev.test.upper", true)
        assertEquals(1, again.usable(PluginKind.FILTER).size)
    }

    @Test fun `a corrupt installed module is listed with its error`() = runBlocking {
        publish("1.0.0", WatPlugins.echo)
        registry.install(url).getOrThrow()
        File(root, "dev.test.upper/plugin.wasm").writeBytes(byteArrayOf(0, 1, 2))
        registry.refresh()
        val p = registry.get("dev.test.upper")!!
        assertNull(p.loaded)
        assertNotNull(p.error)
        assertFalse(p.usable)
    }
}
