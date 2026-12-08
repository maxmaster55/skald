/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import com.skald.domain.tts.EngineEffect
import com.skald.domain.tts.EngineEvent
import com.skald.domain.tts.EngineSlot
import com.skald.domain.tts.TtsEngine
import com.skald.domain.tts.TtsEngineId
import com.skald.domain.tts.TtsEngineLifecycle
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Runs [TtsEngineLifecycle] for every engine: one lock, one slot per engine,
 * effects executed against the real [TtsEngine].
 *
 * Keeps at most one *idle* engine resident: acquiring an engine frees every
 * other idle one, and a lease released on an engine that is no longer the
 * most recently acquired frees it. Leased engines are never freed, so two can
 * be resident at once while e.g. a pinned generation and narration overlap.
 */
class TtsEngineLeases(
    private val engineFor: (TtsEngineId) -> TtsEngine,
    /** Brings [TtsEngine] up; the provider sets execution provider/threads first. */
    private val load: suspend (TtsEngine) -> Result<Unit>
) {
    private val lock = Mutex()
    private val slots = mutableMapOf<TtsEngineId, EngineSlot>()
    private var nextLease = 0L
    private var current: TtsEngineId? = null

    fun slot(id: TtsEngineId): EngineSlot = slots[id] ?: EngineSlot.Unloaded

    suspend fun acquire(id: TtsEngineId): Result<TtsEngineLease> = lock.withLock {
        val engine = engineFor(id)
        val lease = ++nextLease
        // Free idle engines first so two ONNX sessions never coexist just
        // because the user switched voice. Leased ones survive the evict.
        slots.keys.filter { it != id }.forEach { step(it, EngineEvent.Evict) }
        if (EngineEffect.Load in step(id, EngineEvent.Acquire(lease)).effects) {
            val loaded = try {
                load(engine)
            } catch (t: Throwable) {
                step(id, EngineEvent.LoadFailed(lease))
                throw t
            }
            step(id, if (loaded.isSuccess) EngineEvent.LoadSucceeded(lease) else EngineEvent.LoadFailed(lease))
            loaded.exceptionOrNull()?.let { return@withLock Result.failure(it) }
        }
        val slot = slot(id)
        check(slot is EngineSlot.Leased && lease in slot.leases) { "Engine $id not leasable in $slot" }
        current = id
        Result.success(TtsEngineLease(id, engine, lease, this))
    }

    internal suspend fun release(lease: TtsEngineLease, freeIfIdle: Boolean) {
        // A cancelled holder must still hand its lease back, or the engine
        // (a few hundred MB of weights) is pinned for the rest of the process.
        withContext(NonCancellable) {
            lock.withLock {
                step(lease.id, EngineEvent.Release(lease.token, freeIfIdle || lease.id != current))
            }
        }
    }

    /** Free [id] if nobody holds it. False when a lease keeps it loaded. */
    suspend fun evict(id: TtsEngineId): Boolean = lock.withLock {
        step(id, EngineEvent.Evict)
        slot(id) == EngineSlot.Unloaded
    }

    /**
     * Gives [block] exclusive ownership of an unleased engine; it may load and
     * free it at will and must leave it freed. Returns null without running
     * [block] when the engine is in use, since a probe would unload it.
     */
    suspend fun <T> probe(id: TtsEngineId, block: suspend (TtsEngine) -> T): T? = lock.withLock {
        val engine = engineFor(id)
        step(id, EngineEvent.ProbeStarted)
        if (slot(id) != EngineSlot.Probing) return@withLock null
        try {
            block(engine)
        } finally {
            withContext(NonCancellable) { engine.release() }
            step(id, EngineEvent.ProbeFinished)
        }
    }

    private suspend fun step(id: TtsEngineId, event: EngineEvent) =
        TtsEngineLifecycle.reduce(slot(id), event).also { next ->
            slots[id] = next.slot
            if (EngineEffect.Free in next.effects) engineFor(id).release()
        }
}

/**
 * A claim on a loaded engine. [engine] stays loaded until every lease on it
 * is closed. Closing twice is harmless.
 */
class TtsEngineLease internal constructor(
    val id: TtsEngineId,
    val engine: TtsEngine,
    internal val token: Long,
    private val owner: TtsEngineLeases
) {
    /** [freeIfIdle]: free the weights now if this was the last lease (background jobs). */
    suspend fun close(freeIfIdle: Boolean = false) = owner.release(this, freeIfIdle)
}
