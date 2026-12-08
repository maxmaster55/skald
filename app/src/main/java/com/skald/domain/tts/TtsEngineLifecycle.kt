/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.tts

/**
 * Who owns one TTS engine instance right now.
 *
 * Every engine is a process-wide singleton shared by live narration, the
 * audiobook generator, the voice preview and the hardware probes. Each user
 * takes a lease; an engine with any lease outstanding is never freed, so the
 * generator finishing cannot pull the engine out from under paused narration,
 * and opening the reader cannot unload the engine a pinned generation uses.
 */
sealed interface EngineSlot {
    /** No native resources held. */
    data object Unloaded : EngineSlot

    /** The first lease is waiting on a load. */
    data class Loading(val lease: Long) : EngineSlot

    /** Loaded and warm, nobody holds it: the only state that may be freed. */
    data object Idle : EngineSlot

    /** Loaded and in use by [leases]. Never freed. */
    data class Leased(val leases: Set<Long>) : EngineSlot

    /** A hardware probe owns it exclusively and loads/frees it itself. */
    data object Probing : EngineSlot
}

sealed interface EngineEvent {
    data class Acquire(val lease: Long) : EngineEvent
    data class LoadSucceeded(val lease: Long) : EngineEvent
    data class LoadFailed(val lease: Long) : EngineEvent

    /** [freeIfIdle]: free the engine when this was the last lease. */
    data class Release(val lease: Long, val freeIfIdle: Boolean) : EngineEvent

    /** Someone wants the memory back (engine switch, provider change, uninstall). */
    data object Evict : EngineEvent
    data object ProbeStarted : EngineEvent
    data object ProbeFinished : EngineEvent
}

sealed interface EngineEffect {
    data object Load : EngineEffect
    data object Free : EngineEffect
}

data class EngineStep(val slot: EngineSlot, val effects: List<EngineEffect> = emptyList())

object TtsEngineLifecycle {

    fun reduce(slot: EngineSlot, event: EngineEvent): EngineStep = when (event) {
        is EngineEvent.Acquire -> when (slot) {
            EngineSlot.Unloaded -> EngineStep(EngineSlot.Loading(event.lease), listOf(EngineEffect.Load))
            EngineSlot.Idle -> EngineStep(EngineSlot.Leased(setOf(event.lease)))
            is EngineSlot.Leased -> EngineStep(EngineSlot.Leased(slot.leases + event.lease))
            // Callers serialise on one lock, so these are refusals, not queues.
            is EngineSlot.Loading, EngineSlot.Probing -> EngineStep(slot)
        }

        is EngineEvent.LoadSucceeded ->
            if (slot is EngineSlot.Loading && slot.lease == event.lease) {
                EngineStep(EngineSlot.Leased(setOf(event.lease)))
            } else EngineStep(slot)

        is EngineEvent.LoadFailed ->
            if (slot is EngineSlot.Loading && slot.lease == event.lease) {
                EngineStep(EngineSlot.Unloaded)
            } else EngineStep(slot)

        is EngineEvent.Release -> when {
            slot !is EngineSlot.Leased || event.lease !in slot.leases -> EngineStep(slot)
            slot.leases.size > 1 -> EngineStep(EngineSlot.Leased(slot.leases - event.lease))
            event.freeIfIdle -> EngineStep(EngineSlot.Unloaded, listOf(EngineEffect.Free))
            else -> EngineStep(EngineSlot.Idle)
        }

        EngineEvent.Evict ->
            if (slot == EngineSlot.Idle) EngineStep(EngineSlot.Unloaded, listOf(EngineEffect.Free))
            else EngineStep(slot)

        EngineEvent.ProbeStarted -> when (slot) {
            EngineSlot.Unloaded -> EngineStep(EngineSlot.Probing)
            EngineSlot.Idle -> EngineStep(EngineSlot.Probing, listOf(EngineEffect.Free))
            else -> EngineStep(slot)
        }

        EngineEvent.ProbeFinished ->
            // The probe leaves the engine released (see TtsEngineProvider.probeSpeech).
            if (slot == EngineSlot.Probing) EngineStep(EngineSlot.Unloaded) else EngineStep(slot)
    }
}
