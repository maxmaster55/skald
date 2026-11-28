/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import android.os.Build
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Chicory on ART: the JVM tests cannot show that the interpreter, its
 * ByteBufferMemory and the D8-backported JDK calls work on a device. Run with
 * `adb shell am instrument -w -e class com.skald.data.plugin.PluginHostDeviceTest
 * com.skald.debug.test/androidx.test.runner.AndroidJUnitRunner`.
 */
@RunWith(AndroidJUnit4::class)
class PluginHostDeviceTest {

    private val host = PluginHost(PluginServices({ _, _, _, _, _ -> error("no http") }, { NoKv }, PluginBookAccess.NONE))

    private fun manifest(limits: PluginLimits? = null) =
        PluginManifest(id = "device.test", name = "Device", version = "1.0.0", kind = PluginKind.FILTER, limits = limits)

    private fun wasm(b64: String) = Base64.decode(b64, Base64.DEFAULT)

    @Test fun echoRoundTrip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return // documented: plugins need Android 9+
        val plugin = host.load(manifest(), wasm(ECHO))
        val out = runBlocking { host.invoke(plugin, "filter", JsonObject(mapOf("text" to JsonPrimitive("héllo")))) }
        assertEquals("héllo", out.jsonObject["args"]!!.jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test fun fuelStopsALoop() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val plugin = host.load(manifest(PluginLimits(fuel = 200_000)), wasm(SPIN))
        try {
            runBlocking { host.invoke(plugin, "filter") }
            fail("loop returned")
        } catch (_: PluginException.OutOfFuel) {
        }
    }

    private object NoKv : PluginKvStore {
        override fun get(key: String): String? = null
        override fun put(key: String, value: String?) = Unit
    }

    private companion object {
        // Generated from WAT with Chicory's wat2wasm: echo = WatPlugins.echo, spin = endless loop.
        const val ECHO = "AGFzbQEAAAABDAJgAX8Bf2ACf38BfgMDAgABBQMBAAEGBwF/AUGAIAsHJwMGbWVtb3J5AgALc2thbGRfYWxsb2MAAAxza2FsZF9pbnZva2UAAQpTAhEBAX8jACEBIwAgAGokACABCz8BAX8gAUEHahAAIQIgAkEAQQb8CgAAIAJBBmogACAB/AoAACACIAFBBmpqQf0AOgAAIAKtQiCGIAFBB2qthAsLDAEAQQALBnsib2siOg=="
        const val SPIN = "AGFzbQEAAAABDAJgAX8Bf2ACf38BfgMDAgABBQMBAAEHJwMGbWVtb3J5AgALc2thbGRfYWxsb2MAAAxza2FsZF9pbnZva2UAAQoRAgUAQYAICwkAA0AMAAtCAAs="
    }
}
