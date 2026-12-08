/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Decides when a TTS engine may be released.
 *
 * Loading one engine frees the others so voice comparison does not pile up
 * ONNX sessions, but an engine someone is speaking with must survive that:
 * a voice preview or a hardware probe used to unload narration's engine
 * mid-chapter. Long-lived users take a lease; loads, releases and probes run
 * under one lock and never release a leased engine.
 */
class EngineOwnership<K>(private val releaseEngine: suspend (K) -> Unit) {

    private val lifecycle = Mutex()
    private val leases = HashMap<K, Int>()
    private val resident = LinkedHashSet<K>()

    /** Load [id], first releasing every resident engine nobody leases. */
    suspend fun <T> load(id: K, load: suspend () -> Result<T>): Result<T> =
        lifecycle.withLock { loadLocked(id, load) }

    /** Load [id] and keep it loaded until the returned lease is closed. */
    suspend fun <T> lease(id: K, load: suspend () -> Result<T>): Result<EngineLease<T>> =
        lifecycle.withLock {
            loadLocked(id, load).map { engine ->
                synchronized(leases) { leases[id] = (leases[id] ?: 0) + 1 }
                EngineLease(engine) { returnLease(id) }
            }
        }

    /** Run [block] with no load or release in between; it must skip engines [inUse] reports. */
    suspend fun <T> exclusive(block: suspend (inUse: (K) -> Boolean) -> T): T =
        lifecycle.withLock { block(::isLeased) }

    /** Release [id] unless it is leased. Returns whether it was released. */
    suspend fun releaseIfUnused(id: K): Boolean = lifecycle.withLock {
        if (isLeased(id)) return@withLock false
        releaseEngine(id)
        resident.remove(id)
        true
    }

    fun isLeased(id: K): Boolean = synchronized(leases) { (leases[id] ?: 0) > 0 }

    private suspend fun <T> loadLocked(id: K, load: suspend () -> Result<T>): Result<T> {
        resident.filter { it != id && !isLeased(it) }.forEach {
            releaseEngine(it)
            resident.remove(it)
        }
        return load().onSuccess { resident.add(id) }
    }

    private fun returnLease(id: K) = synchronized(leases) {
        val left = (leases[id] ?: 0) - 1
        if (left > 0) leases[id] = left else leases.remove(id)
    }
}

/** Keeps an engine loaded until [close]. Closing twice is harmless. */
class EngineLease<T>(val engine: T, private val onClose: () -> Unit) {
    private val closed = AtomicBoolean(false)

    fun close() {
        if (closed.compareAndSet(false, true)) onClose()
    }
}
