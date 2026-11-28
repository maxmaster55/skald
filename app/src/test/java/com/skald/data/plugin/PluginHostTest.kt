/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PluginHostTest {

    private val logs = mutableListOf<String>()
    private val httpCalls = mutableListOf<String>()
    private val kv = InMemoryKv()
    private val books = object : PluginBookAccess {
        override fun book(bookId: Int) =
            if (bookId == 7) PluginBook(7, "Dune", "Herbert", listOf(PluginChapterInfo(0, "One"))) else null
        override fun chapterText(bookId: Int, chapter: Int) = if (bookId == 7 && chapter == 0) "A beginning." else null
    }
    private val host = PluginHost(
        PluginServices(
            http = { url, _, _, _, _ -> httpCalls += url; PluginHttpResponse(200, url, "<html>hi</html>") },
            kv = kv,
            books = books,
            log = { id, level, msg -> logs += "$id/$level/$msg" },
            activity = { since -> listOf(PluginReadingEvent(7, "Dune", 1_000_000, 0.5f)).filter { it.time >= since } },
            clock = { 1_000_000 + 86_400L },
            tzOffsetMinutes = { 120 }
        )
    )

    private fun manifest(
        kind: PluginKind = PluginKind.FILTER,
        permissions: Set<PluginPermission> = emptySet(),
        hosts: List<String> = emptyList(),
        limits: PluginLimits? = null,
        id: String = "test.plugin"
    ) = PluginManifest(id = id, name = "Test", version = "1.0.0", kind = kind,
        permissions = permissions, allowedHosts = hosts, limits = limits)

    private fun call(m: PluginManifest, wasm: ByteArray, fn: String = "filter", args: JsonElement = JsonObject(emptyMap())) =
        runBlocking { host.invoke(host.load(m, wasm), fn, args) }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
        try { block() } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("expected ${T::class.simpleName}, got $e", e)
        }
        fail("expected ${T::class.simpleName}")
        throw IllegalStateException()
    }

    /** The host response envelope a proxy plugin passed back. */
    private fun proxied(m: PluginManifest, import: String, request: String) =
        call(m, WatPlugins.proxy(import, request)).jsonObject

    @Test fun `request envelope round-trips through linear memory`() {
        val out = call(manifest(), WatPlugins.echo, "filter", JsonObject(mapOf("text" to JsonPrimitive("héllo ✓"))))
        assertEquals("filter", out.jsonObject["fn"]!!.jsonPrimitive.content)
        assertEquals("héllo ✓", out.jsonObject["args"]!!.jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test fun `err envelope becomes Failed`() {
        val e = assertThrows<PluginException.Failed> { call(manifest(), WatPlugins.constant("""{"err":"nope"}""")) }
        assertTrue(e.message!!.endsWith("nope"))
    }

    @Test fun `garbage response is an ABI error`() {
        assertThrows<PluginException.Abi> { call(manifest(), WatPlugins.constant("""{"neither":1}""")) }
        assertThrows<PluginException.Abi> { call(manifest(), WatPlugins.constant("not json")) }
    }

    @Test fun `log is always linked and capped per call`() {
        call(manifest(), WatPlugins.logger(3))
        assertEquals(listOf("test.plugin/1/hi", "test.plugin/1/hi", "test.plugin/1/hi"), logs)
        logs.clear()
        call(manifest(), WatPlugins.logger(PluginAbi.MAX_LOGS_PER_CALL + 50))
        assertEquals(PluginAbi.MAX_LOGS_PER_CALL, logs.size)
    }

    @Test fun `ungranted import fails at load`() {
        val wasm = WatPlugins.proxy("kv_get", """{"key":"a"}""")
        assertThrows<PluginException.Link> { host.load(manifest(), wasm) }
        host.load(manifest(permissions = setOf(PluginPermission.STORAGE)), wasm)
    }

    @Test fun `http_get import is refused to filters even when imported`() {
        val wasm = WatPlugins.proxy("http_get", """{"url":"https://example.com/"}""")
        assertThrows<PluginException.Link> { host.load(manifest(kind = PluginKind.FILTER), wasm) }
    }

    @Test fun `wasi and foreign imports fail at load`() {
        val wasi = WatPlugins.module(
            imports = """(import "wasi_snapshot_preview1" "fd_write" (func (param i32 i32 i32 i32) (result i32)))""",
            body = "(i64.const 0)"
        )
        assertThrows<PluginException.Link> { host.load(manifest(), wasi) }
        val wrongType = WatPlugins.module(imports = """(import "skald" "log" (func (param i32)))""", body = "(i64.const 0)")
        assertThrows<PluginException.Link> { host.load(manifest(), wrongType) }
    }

    @Test fun `missing exports are ABI errors`() {
        val bytes = com.dylibso.chicory.wabt.Wat2Wasm.parse("""(module (memory (export "memory") 1))""")
        assertThrows<PluginException.Abi> { host.load(manifest(), bytes) }
        assertThrows<PluginException.Link> { host.load(manifest(), byteArrayOf(0, 1, 2, 3)) }
    }

    @Test fun `sha256 in manifest must match the module`() {
        val wasm = WatPlugins.echo
        host.load(manifest().copy(sha256 = PluginHost.sha256Hex(wasm)), wasm)
        assertThrows<PluginException.Install> { host.load(manifest().copy(sha256 = "0".repeat(64)), wasm) }
    }

    @Test fun `infinite loop runs out of fuel`() {
        assertThrows<PluginException.OutOfFuel> { call(manifest(limits = PluginLimits(fuel = 100_000)), WatPlugins.spin) }
    }

    @Test fun `infinite loop hits the time limit`() {
        val start = System.nanoTime()
        assertThrows<PluginException.Timeout> {
            call(manifest(limits = PluginLimits(fuel = 500_000_000, timeoutMs = 200)), WatPlugins.spin)
        }
        assertTrue("took too long", (System.nanoTime() - start) / 1_000_000 < 3_000)
    }

    @Test fun `trap is reported, host survives`() {
        assertThrows<PluginException.Trap> { call(manifest(), WatPlugins.trap) }
        call(manifest(), WatPlugins.echo)
    }

    @Test fun `memory cannot grow past the cap`() {
        val m = manifest(limits = PluginLimits(memoryPages = 4))
        assertEquals(JsonPrimitive("grown"), call(m, WatPlugins.grow(2)))
        assertEquals(JsonPrimitive("denied"), call(m, WatPlugins.grow(8)))
        // A module that declares more initial memory than allowed does not load.
        assertThrows<PluginException.Link> { host.load(m, WatPlugins.grow(1, memory = "8")) }
    }

    @Test fun `http_get reaches only allowed https hosts`() {
        val m = manifest(PluginKind.SOURCE, setOf(PluginPermission.HTTP), listOf("example.com", "*.cdn.net"))
        val ok = proxied(m, "http_get", """{"url":"https://example.com/a"}""")
        assertEquals(200, ok["ok"]!!.jsonObject["status"]!!.jsonPrimitive.int)
        assertEquals("<html>hi</html>", ok["ok"]!!.jsonObject["body"]!!.jsonPrimitive.content)
        proxied(m, "http_get", """{"url":"https://img.cdn.net/x.png"}""")
        assertEquals(listOf("https://example.com/a", "https://img.cdn.net/x.png"), httpCalls)

        for (bad in listOf("https://evil.com/", "http://example.com/", "https://example.com.evil.com/", "https://cdn.net/")) {
            val r = proxied(m, "http_get", """{"url":"$bad"}""")
            assertTrue("$bad should be refused: $r", r["err"] != null)
        }
        assertEquals(2, httpCalls.size)
    }

    @Test fun `kv storage is per plugin and persists across calls`() {
        val a = manifest(permissions = setOf(PluginPermission.STORAGE), id = "plugin.a")
        val b = manifest(permissions = setOf(PluginPermission.STORAGE), id = "plugin.b")
        assertEquals(JsonNull, proxied(a, "kv_put", """{"key":"k","value":"v1"}""")["ok"])
        assertEquals(JsonPrimitive("v1"), proxied(a, "kv_get", """{"key":"k"}""")["ok"])
        assertEquals(JsonNull, proxied(b, "kv_get", """{"key":"k"}""")["ok"])
        proxied(a, "kv_put", """{"key":"k","value":null}""")
        assertEquals(JsonNull, proxied(a, "kv_get", """{"key":"k"}""")["ok"])
        assertTrue(proxied(a, "kv_get", """{"key":""}""")["err"] != null)
    }

    @Test fun `book access for filters and widgets`() {
        val m = manifest(PluginKind.WIDGET, setOf(PluginPermission.BOOK))
        val info = proxied(m, "book_info", """{"bookId":7}""")["ok"]!!.jsonObject
        assertEquals("Dune", info["title"]!!.jsonPrimitive.content)
        assertEquals(JsonPrimitive("A beginning."), proxied(m, "chapter_text", """{"bookId":7,"chapter":0}""")["ok"])
        assertTrue(proxied(m, "chapter_text", """{"bookId":8,"chapter":0}""")["err"] != null)
        assertTrue(proxied(m, "book_info", """{"bookId":"x"}""")["err"] != null)
    }

    @Test fun `reading_stats gives widgets the clock and book opens`() {
        val m = manifest(PluginKind.WIDGET, setOf(PluginPermission.ACTIVITY))
        val ok = proxied(m, "reading_stats", """{"days":2}""")["ok"]!!.jsonObject
        assertEquals(1_086_400, ok["now"]!!.jsonPrimitive.int)
        assertEquals(120, ok["tzOffsetMinutes"]!!.jsonPrimitive.int)
        assertEquals(7, ok["events"]!!.jsonArray[0].jsonObject["bookId"]!!.jsonPrimitive.int)
        assertTrue(proxied(m, "reading_stats", "{}")["ok"]!!.jsonObject["events"]!!.jsonArray.isNotEmpty())
        assertTrue(proxied(m, "reading_stats", """{"days":0}""")["err"] != null)
        assertThrows<PluginException.Link> { host.load(manifest(PluginKind.WIDGET), WatPlugins.proxy("reading_stats", "{}")) }
    }

    @Test fun `widget render receives now`() {
        val card = runBlocking {
            PluginWidget(host.load(manifest(PluginKind.WIDGET), WatPlugins.cardEcho), host).render(7, null)
        }
        assertEquals("echo", PluginWidget.typeOf(card))
        val req = card["req"]!!.jsonObject
        assertEquals("render", req["fn"]!!.jsonPrimitive.content)
        assertEquals(1_086_400, req["args"]!!.jsonObject["now"]!!.jsonPrimitive.int)
        assertEquals(120, req["args"]!!.jsonObject["tzOffsetMinutes"]!!.jsonPrimitive.int)
        assertEquals(7, req["args"]!!.jsonObject["bookId"]!!.jsonPrimitive.int)
        // A response that is not a card is an ABI error.
        val notCard = host.load(manifest(PluginKind.WIDGET), WatPlugins.echo)
        val e = assertThrows<PluginException.Abi> { runBlocking { PluginWidget(notCard, host).render(7, null) } }
        assertTrue(e.message!!.contains("no type"))
    }

    @Test fun `call stats track consecutive failures`() {
        val bad = host.load(manifest(id = "bad.plugin"), WatPlugins.trap)
        repeat(3) { assertThrows<PluginException.Trap> { runBlocking { host.invoke(bad, "filter") } } }
        assertEquals(3, host.stats.value["bad.plugin"]!!.consecutiveFailures)
        call(manifest(id = "good.plugin"), WatPlugins.echo)
        assertEquals(0, host.stats.value["good.plugin"]!!.consecutiveFailures)
        assertEquals(1_086_400L, host.stats.value["good.plugin"]!!.lastSuccessAt)
    }

    @Test fun `a fresh instance per call keeps no state`() {
        // grow(2) twice: if memory leaked across calls the second would exceed the 4-page cap.
        val m = manifest(limits = PluginLimits(memoryPages = 3))
        val plugin = host.load(m, WatPlugins.grow(2))
        repeat(2) { assertEquals(JsonPrimitive("grown"), runBlocking { host.invoke(plugin, "filter") }) }
    }
}

class InMemoryKv : PluginKvStoreFactory {
    private val stores = mutableMapOf<String, MutableMap<String, String>>()
    override fun forPlugin(pluginId: String): PluginKvStore {
        val map = stores.getOrPut(pluginId) { mutableMapOf() }
        return object : PluginKvStore {
            override fun get(key: String) = map[key]
            override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
        }
    }
}
