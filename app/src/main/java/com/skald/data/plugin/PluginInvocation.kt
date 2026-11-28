/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import com.dylibso.chicory.runtime.ExecutionListener
import com.dylibso.chicory.runtime.HostFunction
import com.dylibso.chicory.runtime.ImportFunction
import com.dylibso.chicory.runtime.Instance
import com.dylibso.chicory.wasm.types.FunctionType
import com.dylibso.chicory.wasm.types.ValType
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** State of one [PluginHost.invokeBlocking] call: fuel, deadline, guest memory I/O and host imports. */
internal class PluginInvocation(
    private val plugin: LoadedPlugin,
    private val services: PluginServices,
    private val deadlineNanos: Long
) {
    lateinit var instance: Instance
    private val manifest get() = plugin.manifest
    private var fuelLeft = plugin.limits.fuel
    private var logs = 0

    fun meter(): ExecutionListener = ExecutionListener { _, _ ->
        if (--fuelLeft < 0) throw FuelExhausted()
        if (fuelLeft and 0xfff == 0L && System.nanoTime() > deadlineNanos) throw DeadlineExceeded()
    }

    private fun remainingMs(): Long {
        val ms = (deadlineNanos - System.nanoTime()) / 1_000_000
        if (ms <= 0) throw DeadlineExceeded()
        return ms
    }

    // ---- guest memory --------------------------------------------------------------------------

    /** Copies [bytes] into a buffer from the guest's `skald_alloc`; returns (ptr, len). */
    fun writeGuest(bytes: ByteArray): Pair<Int, Int> {
        val ptr = instance.export(PluginAbi.EXPORT_ALLOC).apply(bytes.size.toLong())[0].toInt()
        checkRange(ptr, bytes.size)
        instance.memory().write(ptr, bytes)
        return ptr to bytes.size
    }

    fun readGuest(packed: Long, max: Int): ByteArray =
        readGuest(PluginAbi.ptrOf(packed), PluginAbi.lenOf(packed), max)

    fun readGuest(ptr: Int, len: Int, max: Int): ByteArray {
        if (len < 0 || len > max) throw PluginException.Abi("${manifest.id}: buffer of ${len.toUInt()} bytes exceeds $max")
        if (len == 0) return ByteArray(0)
        checkRange(ptr, len)
        return instance.memory().readBytes(ptr, len)
    }

    private fun checkRange(ptr: Int, len: Int) {
        val end = ptr.toUInt().toLong() + len
        val size = instance.memory().pages().toLong() * 65_536
        if (end > size) throw PluginException.Abi("${manifest.id}: buffer ${ptr.toUInt()}+$len is outside memory")
    }

    fun parseEnvelope(bytes: ByteArray, fn: String): JsonElement {
        val obj = try {
            Json.parseToJsonElement(bytes.decodeToString()).jsonObject
        } catch (e: IllegalArgumentException) {
            throw PluginException.Abi("${manifest.id}.$fn: response is not a JSON object", e)
        }
        obj["err"]?.let { throw PluginException.Failed("${manifest.id}.$fn: ${(it as? JsonPrimitive)?.contentOrNull ?: it}") }
        return obj["ok"] ?: throw PluginException.Abi("${manifest.id}.$fn: response has neither ok nor err")
    }

    // ---- host imports --------------------------------------------------------------------------

    fun hostFunctions(): List<ImportFunction> {
        val granted = importTypes(manifest.permissions)
        return buildList {
            add(HostFunction(PluginAbi.IMPORT_MODULE, PluginAbi.IMPORT_LOG, LOG_TYPE) { _, args ->
                log(args[0].toInt(), args[1].toInt(), args[2].toInt()); null
            })
            fun json(name: String, handler: (JsonObject) -> JsonElement) {
                if (name !in granted) return
                add(HostFunction(PluginAbi.IMPORT_MODULE, name, JSON_TYPE) { _, args ->
                    longArrayOf(jsonCall(args[0].toInt(), args[1].toInt(), handler))
                })
            }
            json(PluginAbi.IMPORT_HTTP_GET, ::httpGet)
            json(PluginAbi.IMPORT_KV_GET, ::kvGet)
            json(PluginAbi.IMPORT_KV_PUT, ::kvPut)
            json(PluginAbi.IMPORT_BOOK_INFO, ::bookInfo)
            json(PluginAbi.IMPORT_CHAPTER_TEXT, ::chapterText)
            json(PluginAbi.IMPORT_READING_STATS, ::readingStats)
        }
    }

    /** Reads a JSON request, runs [handler], writes `{"ok":..}`/`{"err":..}` back into the guest. */
    private fun jsonCall(ptr: Int, len: Int, handler: (JsonObject) -> JsonElement): Long {
        val envelope = try {
            val req = Json.parseToJsonElement(readGuest(ptr, len, PluginAbi.MAX_RESULT_BYTES).decodeToString()).jsonObject
            JsonObject(mapOf("ok" to handler(req)))
        } catch (e: DeadlineExceeded) {
            throw e
        } catch (e: PluginException.Abi) {
            throw e
        } catch (e: Exception) {
            // Host-side failures are the plugin's to handle, never a trap.
            JsonObject(mapOf("err" to JsonPrimitive(e.message ?: e.javaClass.simpleName)))
        }
        val (outPtr, outLen) = writeGuest(envelope.toString().encodeToByteArray())
        return PluginAbi.pack(outPtr, outLen)
    }

    private fun log(level: Int, ptr: Int, len: Int) {
        if (logs++ >= PluginAbi.MAX_LOGS_PER_CALL) return
        val bytes = readGuest(ptr, minOf(len.toUInt(), PluginAbi.MAX_LOG_BYTES.toUInt()).toInt(), PluginAbi.MAX_LOG_BYTES)
        services.log.log(manifest.id, level.coerceIn(0, 3), bytes.decodeToString())
    }

    private fun httpGet(req: JsonObject): JsonElement {
        val url = req.string("url")
        val hosts = manifest.allowedHosts
        if (!urlAllowed(url, hosts)) throw SecurityException("url not allowed: $url (https on ${hosts.joinToString()} only)")
        val headers = (req["headers"] as? JsonObject).orEmpty()
            .mapValues { (_, v) -> (v as? JsonPrimitive)?.contentOrNull ?: v.toString() }
        val res = services.http.get(url, headers, remainingMs(), PluginAbi.MAX_HTTP_BODY_BYTES) { urlAllowed(it, hosts) }
        return JsonObject(mapOf("status" to JsonPrimitive(res.status), "url" to JsonPrimitive(res.url), "body" to JsonPrimitive(res.body)))
    }

    private fun kvGet(req: JsonObject): JsonElement =
        JsonPrimitive(services.kv.forPlugin(manifest.id).get(kvKey(req)))

    private fun kvPut(req: JsonObject): JsonElement {
        val key = kvKey(req)
        val value = (req["value"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
        require(value == null || value.encodeToByteArray().size <= PluginAbi.MAX_KV_VALUE_BYTES) {
            "value exceeds ${PluginAbi.MAX_KV_VALUE_BYTES} bytes"
        }
        services.kv.forPlugin(manifest.id).put(key, value)
        return JsonNull
    }

    private fun kvKey(req: JsonObject): String = req.string("key").also {
        require(it.length in 1..PluginAbi.MAX_KV_KEY_CHARS) { "key must be 1..${PluginAbi.MAX_KV_KEY_CHARS} chars" }
    }

    private fun bookInfo(req: JsonObject): JsonElement {
        val id = req.int("bookId")
        val book = services.books.book(id) ?: throw NoSuchElementException("no book $id")
        return Json.encodeToJsonElement(book)
    }

    private fun chapterText(req: JsonObject): JsonElement {
        val id = req.int("bookId")
        val chapter = req.int("chapter")
        return JsonPrimitive(services.books.chapterText(id, chapter) ?: throw NoSuchElementException("no chapter $chapter in book $id"))
    }

    private fun readingStats(req: JsonObject): JsonElement {
        val days = (req["days"] as? JsonPrimitive)?.intOrNull ?: PluginAbi.DEFAULT_ACTIVITY_DAYS
        require(days in 1..PluginAbi.MAX_ACTIVITY_DAYS) { "days must be 1..${PluginAbi.MAX_ACTIVITY_DAYS}" }
        val now = services.clock()
        val events = services.activity.readingEvents(now - days * 86_400L)
        return JsonObject(mapOf(
            "now" to JsonPrimitive(now),
            "tzOffsetMinutes" to JsonPrimitive(services.tzOffsetMinutes()),
            "events" to Json.encodeToJsonElement(events)
        ))
    }

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: throw SerializationException("missing string '$key'")

    private fun JsonObject.int(key: String): Int =
        (this[key] as? JsonPrimitive)?.intOrNull ?: throw SerializationException("missing int '$key'")

    companion object {
        private val LOG_TYPE = FunctionType.of(listOf(ValType.I32, ValType.I32, ValType.I32), emptyList())
        private val JSON_TYPE = FunctionType.of(listOf(ValType.I32, ValType.I32), listOf(ValType.I64))

        /** Import name -> type for the imports [permissions] grant (`log` always). */
        fun importTypes(permissions: Set<PluginPermission>): Map<String, FunctionType> = buildMap {
            put(PluginAbi.IMPORT_LOG, LOG_TYPE)
            if (PluginPermission.HTTP in permissions) put(PluginAbi.IMPORT_HTTP_GET, JSON_TYPE)
            if (PluginPermission.STORAGE in permissions) {
                put(PluginAbi.IMPORT_KV_GET, JSON_TYPE)
                put(PluginAbi.IMPORT_KV_PUT, JSON_TYPE)
            }
            if (PluginPermission.BOOK in permissions) {
                put(PluginAbi.IMPORT_BOOK_INFO, JSON_TYPE)
                put(PluginAbi.IMPORT_CHAPTER_TEXT, JSON_TYPE)
            }
            if (PluginPermission.ACTIVITY in permissions) put(PluginAbi.IMPORT_READING_STATS, JSON_TYPE)
        }
    }
}
