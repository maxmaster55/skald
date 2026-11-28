/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PluginManifestTest {

    private fun invalid(json: String) {
        try {
            PluginManifest.parse(json).validate()
            fail("accepted: $json")
        } catch (_: PluginException.InvalidManifest) {
        }
    }

    @Test fun `parses the documented example`() {
        val m = PluginManifest.parse(
            """{"abi":1,"id":"dev.example.rot13","name":"ROT13","version":"1.0.0","kind":"filter",
               "permissions":["storage","book"],"limits":{"fuel":10,"timeoutMs":20,"memoryPages":3},"extra":true}"""
        ).validate()
        assertEquals(PluginKind.FILTER, m.kind)
        assertEquals(setOf(PluginPermission.STORAGE, PluginPermission.BOOK), m.permissions)
        assertEquals("plugin.wasm", m.wasm)
        assertEquals(ResolvedLimits(10, 20, 3), m.limits!!.resolve())
    }

    @Test fun `permission rules per kind`() {
        invalid("""{"id":"a.b.c","name":"x","version":"1.0.0","kind":"filter","permissions":["http"],"allowedHosts":["a.com"]}""")
        invalid("""{"id":"a.b.c","name":"x","version":"1.0.0","kind":"source","permissions":["http"]}""")
        invalid("""{"id":"a.b.c","name":"x","version":"1.0.0","kind":"source","permissions":["book"]}""")
        invalid("""{"id":"a.b.c","name":"x","version":"1.0.0","kind":"widget","allowedHosts":["a.com"]}""")
        invalid("""{"id":"a.b.c","name":"x","version":"1.0.0","kind":"filter","permissions":["activity"]}""")
        PluginManifest.parse("""{"id":"a.b.c","name":"x","version":"1.0.0","kind":"widget","permissions":["activity","book"]}""").validate()
        invalid("""{"id":"a.b.c","name":"x","version":"1.0.0","kind":"source","permissions":["http"],"allowedHosts":["https://a.com"]}""")
        PluginManifest.parse(
            """{"id":"a.b.c","name":"x","version":"1.0.0","kind":"source","permissions":["http","storage"],"allowedHosts":["a.com","*.b.org"]}"""
        ).validate()
    }

    @Test fun `field rules`() {
        invalid("""{"id":"A","name":"x","version":"1.0.0","kind":"filter"}""")
        invalid("""{"id":"../etc","name":"x","version":"1.0.0","kind":"filter"}""")
        invalid("""{"id":"a.b.c","name":"x","version":"1.0","kind":"filter"}""")
        invalid("""{"id":"a.b.c","name":"x","version":"1.0.0","kind":"filter","abi":2}""")
        invalid("""{"id":"a.b.c","name":"x","version":"1.0.0","kind":"nope"}""")
        invalid("""{"id":"a.b.c","name":"x","version":"1.0.0","kind":"filter","sha256":"ABC"}""")
        invalid("not json")
    }

    @Test fun `limits are clamped to the host ceiling`() {
        val r = PluginLimits(fuel = Long.MAX_VALUE, timeoutMs = 10_000_000, memoryPages = 65_536).resolve()
        assertEquals(PluginLimits.CEILING.fuel, r.fuel)
        assertEquals(PluginLimits.CEILING.timeoutMs, r.timeoutMs)
        assertEquals(PluginLimits.CEILING.memoryPages, r.memoryPages)
        assertEquals(PluginLimits.DEFAULT.fuel, PluginLimits().resolve().fuel)
    }

    @Test fun `versions order numerically`() {
        assertTrue(PluginVersion.parse("1.10.0") > PluginVersion.parse("1.9.9"))
        assertTrue(PluginVersion.parse("2.0.0") > PluginVersion.parse("1.99.99"))
        assertEquals(0, PluginVersion.parse("1.2.3").compareTo(PluginVersion.parse("1.2.3")))
    }

    @Test fun `host allowlist`() {
        val hosts = listOf("example.com", "*.cdn.net")
        assertTrue(urlAllowed("https://example.com/x?y", hosts))
        assertTrue(urlAllowed("https://EXAMPLE.com/", hosts))
        assertTrue(urlAllowed("https://a.b.cdn.net/", hosts))
        assertFalse(urlAllowed("https://cdn.net/", hosts))
        assertFalse(urlAllowed("https://xcdn.net/", hosts))
        assertFalse(urlAllowed("http://example.com/", hosts))
        assertFalse(urlAllowed("https://example.com.evil.org/", hosts))
        assertFalse(urlAllowed("https://evil.org/@example.com", hosts))
        assertFalse(urlAllowed("https://example.com@evil.org/", hosts))
        assertFalse(urlAllowed("file:///etc/passwd", hosts))
        assertFalse(urlAllowed("not a url", hosts))
    }

    @Test fun `abi packing is unsigned`() {
        val packed = PluginAbi.pack(0x8000_0000.toInt(), 0xffff_fff0.toInt())
        assertEquals(0x8000_0000.toInt(), PluginAbi.ptrOf(packed))
        assertEquals(0xffff_fff0.toInt(), PluginAbi.lenOf(packed))
    }
}
