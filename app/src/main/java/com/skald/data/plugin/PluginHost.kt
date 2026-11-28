/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.plugin

import com.dylibso.chicory.runtime.ByteBufferMemory
import com.dylibso.chicory.runtime.ChicoryInterruptedException
import com.dylibso.chicory.runtime.ImportValues
import com.dylibso.chicory.runtime.Instance
import com.dylibso.chicory.wasm.ChicoryException
import com.dylibso.chicory.wasm.Parser
import com.dylibso.chicory.wasm.WasmModule
import com.dylibso.chicory.wasm.types.ExternalType
import com.dylibso.chicory.wasm.types.FunctionImport
import com.dylibso.chicory.wasm.types.FunctionType
import com.dylibso.chicory.wasm.types.MemoryLimits
import com.dylibso.chicory.wasm.types.ValType
import com.dylibso.chicory.runtime.Machine
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.function.Function
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A parsed, link-checked module ready to [PluginHost.invoke]. Immutable; safe to share. */
class LoadedPlugin internal constructor(
    val manifest: PluginManifest,
    val sha256: String,
    internal val module: WasmModule,
    internal val limits: ResolvedLimits,
    internal val memoryLimits: MemoryLimits,
    /** Build-time compiled machine (bundled plugins), or null for the interpreter. */
    internal val machine: Function<Instance, Machine>?
) {
    /** True when this module runs as compiled JVM code rather than interpreted. */
    val compiled: Boolean get() = machine != null
}

/** Outcome counters per plugin id, for health badges ("broken" after repeated failures). */
data class PluginCallStats(
    val calls: Long = 0,
    val failures: Long = 0,
    val consecutiveFailures: Int = 0,
    val lastError: String? = null,
    /** Unix seconds of the last successful call. */
    val lastSuccessAt: Long? = null
)

/**
 * Runs plugins on Chicory (pure-JVM interpreter). Each [invoke] gets a fresh
 * instance with fuel, a wall-clock deadline and a memory cap; only the host
 * imports the manifest's permissions grant are linked. Thread-safe.
 */
class PluginHost(
    internal val services: PluginServices,
    private val ceiling: PluginLimits = PluginLimits.CEILING,
    /**
     * Compiled machine for a module sha256 (build-time AOT of the bundled
     * plugins), or null to interpret. Matching on the exact module hash means
     * an updated or downloaded plugin can never pick up stale compiled code.
     */
    private val compiledMachines: (String) -> Function<Instance, Machine>? = { null }
) {
    private val _stats = MutableStateFlow<Map<String, PluginCallStats>>(emptyMap())
    val stats: StateFlow<Map<String, PluginCallStats>> = _stats.asStateFlow()

    /** Forgets [id]'s call history, e.g. after an update replaced the module. */
    fun resetStats(id: String) = _stats.update { it - id }

    private fun record(id: String, error: PluginException?) = _stats.update { all ->
        val s = all[id] ?: PluginCallStats()
        all + (id to if (error == null) {
            s.copy(calls = s.calls + 1, consecutiveFailures = 0, lastSuccessAt = services.clock())
        } else {
            s.copy(calls = s.calls + 1, failures = s.failures + 1, consecutiveFailures = s.consecutiveFailures + 1, lastError = error.message)
        })
    }

    /** Validates [manifest], checks [wasm] against its sha256, parses and link-checks it. */
    fun load(manifest: PluginManifest, wasm: ByteArray): LoadedPlugin {
        manifest.validate()
        val sha = sha256Hex(wasm)
        if (manifest.sha256 != null && manifest.sha256 != sha) {
            throw PluginException.Install("${manifest.id}: sha256 mismatch (expected ${manifest.sha256}, got $sha)")
        }
        val module = try {
            Parser.parse(wasm)
        } catch (e: ChicoryException) {
            throw PluginException.Link("${manifest.id}: not a valid wasm module: ${e.message}", e)
        }
        checkImports(manifest, module)
        checkExports(manifest, module)
        val limits = (manifest.limits ?: PluginLimits()).resolve(ceiling)
        val plugin = LoadedPlugin(manifest, sha, module, limits, memoryLimits(manifest, module, limits), compiledMachines(sha))
        // Instantiate once (no start function, no call) so link and memory
        // problems show at load time rather than on the first call.
        try {
            newInstance(plugin, PluginInvocation(plugin, services, System.nanoTime() + limits.timeoutMs * 1_000_000))
        } catch (e: ChicoryException) {
            throw PluginException.Link("${manifest.id}: cannot instantiate: ${e.message}", e)
        } catch (e: LinkageError) {
            // Chicory's memory needs java.lang.invoke, which Android 8.x (API 26/27) lacks.
            throw PluginException.Link("WASM plugins need Android 9 or newer", e)
        }
        return plugin
    }

    /**
     * Calls entry function [fn] with [args]; returns the plugin's `ok` value.
     * Blocks a Dispatchers.IO thread; cancelling the coroutine stops the plugin.
     */
    suspend fun invoke(
        plugin: LoadedPlugin,
        fn: String,
        args: JsonElement = JsonObject(emptyMap())
    ): JsonElement = runInterruptible(Dispatchers.IO) { invokeBlocking(plugin, fn, args) }

    /** [invoke] without the coroutine wrapper, for callers already on a worker thread. */
    fun invokeBlocking(plugin: LoadedPlugin, fn: String, args: JsonElement): JsonElement = try {
        call(plugin, fn, args).also { record(plugin.manifest.id, null) }
    } catch (e: PluginException) {
        record(plugin.manifest.id, e)
        throw e
    }

    private fun call(plugin: LoadedPlugin, fn: String, args: JsonElement): JsonElement {
        val limits = plugin.limits
        val call = PluginInvocation(plugin, services, System.nanoTime() + limits.timeoutMs * 1_000_000)
        val request = JsonObject(mapOf("fn" to JsonPrimitive(fn), "args" to args)).toString()
        // Compiled code never reaches the instruction listener, so its time
        // limit is an interrupt, which Chicory's compiled loops check.
        val watchdog = if (plugin.compiled) Watchdog(limits.timeoutMs) else null
        try {
            val instance = newInstance(plugin, call)
            call.instance = instance
            val (ptr, len) = call.writeGuest(request.encodeToByteArray())
            val packed = instance.export(PluginAbi.EXPORT_INVOKE).apply(ptr.toLong(), len.toLong())[0]
            return call.parseEnvelope(call.readGuest(packed, PluginAbi.MAX_RESULT_BYTES), fn)
        } catch (e: PluginException) {
            throw e
        } catch (e: FuelExhausted) {
            throw PluginException.OutOfFuel(limits.fuel)
        } catch (e: DeadlineExceeded) {
            throw PluginException.Timeout(limits.timeoutMs)
        } catch (e: ChicoryInterruptedException) {
            if (watchdog?.fired == true) throw PluginException.Timeout(limits.timeoutMs)
            throw CancellationException("plugin call cancelled").apply { initCause(e) }
        } catch (e: StackOverflowError) {
            throw PluginException.Trap("${plugin.manifest.id}.$fn: call stack exhausted", e)
        } catch (e: ChicoryException) {
            // Chicory wraps exceptions thrown from host code and listeners.
            when (val root = rootCause(e)) {
                is FuelExhausted -> throw PluginException.OutOfFuel(limits.fuel)
                is DeadlineExceeded -> throw PluginException.Timeout(limits.timeoutMs)
                is PluginException -> throw root
                else -> throw PluginException.Trap("${plugin.manifest.id}.$fn: ${e.message}", e)
            }
        } finally {
            watchdog?.close()
        }
    }

    /**
     * Interrupts the calling thread after [timeoutMs] unless closed first.
     * [close] clears an interrupt it caused, so the pooled thread goes back clean.
     */
    private class Watchdog(timeoutMs: Long) {
        private val thread = Thread.currentThread()
        private val lock = Any()
        private var open = true
        @Volatile var fired = false
            private set
        private val task = SCHEDULER.schedule({
            synchronized(lock) {
                if (open) { fired = true; thread.interrupt() }
            }
        }, timeoutMs, TimeUnit.MILLISECONDS)

        fun close() {
            synchronized(lock) { open = false }
            task.cancel(false)
            if (fired) Thread.interrupted()
        }
    }

    private fun newInstance(plugin: LoadedPlugin, call: PluginInvocation): Instance =
        Instance.builder(plugin.module)
            .withImportValues(ImportValues.builder().withFunctions(call.hostFunctions()).build())
            .withMemoryLimits(plugin.memoryLimits)
            // ByteArrayMemory (Chicory's default) builds VarHandles in its static
            // initializer, which Android only has from API 33; ByteBufferMemory
            // touches them only behind a fallback.
            .withMemoryFactory(::ByteBufferMemory)
            .apply {
                val machine = plugin.machine
                if (machine != null) withMachineFactory(machine) else withUnsafeExecutionListener(call.meter())
            }
            .withStart(false)
            .build()

    private fun checkImports(manifest: PluginManifest, module: WasmModule) {
        val allowed = PluginInvocation.importTypes(manifest.permissions)
        val imports = module.importSection()
        for (i in 0 until imports.importCount()) {
            val imp = imports.getImport(i)
            val where = "${imp.module()}.${imp.name()}"
            if (imp !is FunctionImport || imp.module() != PluginAbi.IMPORT_MODULE) {
                throw PluginException.Link("${manifest.id}: import $where is not part of the plugin ABI")
            }
            val expected = allowed[imp.name()]
                ?: throw PluginException.Link("${manifest.id}: import $where is not granted by the manifest permissions")
            val actual = module.typeSection().getType(imp.typeIndex())
            if (!actual.typesMatch(expected)) {
                throw PluginException.Link("${manifest.id}: import $where has type $actual, expected $expected")
            }
        }
    }

    private fun checkExports(manifest: PluginManifest, module: WasmModule) {
        val exports = module.exportSection()
        val byName = (0 until exports.exportCount()).map { exports.getExport(it) }.associateBy { it.name() }
        fun requireFunction(name: String, type: FunctionType) {
            val export = byName[name]
            if (export == null || export.exportType() != ExternalType.FUNCTION) {
                throw PluginException.Abi("${manifest.id}: missing function export $name")
            }
            val importedFns = module.importSection().count(ExternalType.FUNCTION)
            val actual = module.functionSection().getFunctionType(export.index() - importedFns, module.typeSection())
            if (!actual.typesMatch(type)) throw PluginException.Abi("${manifest.id}: export $name has type $actual, expected $type")
        }
        if (byName[PluginAbi.EXPORT_MEMORY]?.exportType() != ExternalType.MEMORY) {
            throw PluginException.Abi("${manifest.id}: missing memory export ${PluginAbi.EXPORT_MEMORY}")
        }
        requireFunction(PluginAbi.EXPORT_ALLOC, FunctionType.of(listOf(ValType.I32), listOf(ValType.I32)))
        requireFunction(PluginAbi.EXPORT_INVOKE, FunctionType.of(listOf(ValType.I32, ValType.I32), listOf(ValType.I64)))
    }

    private fun memoryLimits(manifest: PluginManifest, module: WasmModule, limits: ResolvedLimits): MemoryLimits {
        val declared = module.memorySection().orElse(null)?.takeIf { it.memoryCount() > 0 }?.getMemory(0)?.limits()
            ?: throw PluginException.Abi("${manifest.id}: module must define its own memory")
        if (declared.initialPages() > limits.memoryPages) {
            throw PluginException.Link(
                "${manifest.id}: needs ${declared.initialPages()} memory pages, limit is ${limits.memoryPages}"
            )
        }
        return MemoryLimits(declared.initialPages(), minOf(declared.maximumPages(), limits.memoryPages))
    }

    private fun rootCause(e: Throwable): Throwable {
        var c: Throwable = e
        while (c.cause != null && c.cause !== c) {
            c = c.cause!!
            if (c is PluginException || c is FuelExhausted || c is DeadlineExceeded) return c
        }
        return c
    }

    companion object {
        private val SCHEDULER: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "plugin-watchdog").apply { isDaemon = true }
        }

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

/** Thrown from the execution listener; never escapes [PluginHost]. */
internal class FuelExhausted : RuntimeException(null, null, false, false)

internal class DeadlineExceeded : RuntimeException(null, null, false, false)
