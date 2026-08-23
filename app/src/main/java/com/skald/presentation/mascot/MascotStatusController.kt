/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.mascot

import com.maxmaster.materialmascot.live.MascotStatusBus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A real operation state shown by the app-wide reading companion. */
enum class MascotStatus { IDLE, WORKING, SLOW, SUCCESS, ERROR }

enum class MascotOperation { CHAT, ANALYSIS, AUDIOBOOK, MODEL_DOWNLOAD, NARRATION, HARDWARE_TEST, IMPORT, SCAN }

data class MascotStatusState(
    val status: MascotStatus = MascotStatus.IDLE,
    val operation: MascotOperation? = null,
    val greeting: Boolean = false
)

/**
 * Skald's handle on the mascot library's shared status bus.
 *
 * The reference-counted logic itself (SLOW escalation, transient terminal
 * states, ERROR > SUCCESS > SLOW > WORKING priority) lives in the library so
 * any host app gets it; this class only translates the domain-specific
 * operation enum into bus tags and back.
 */
@Singleton
class MascotStatusController @Inject constructor() {
    private val bus = MascotStatusBus()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The library bus every LiveBot reads; provided via LocalMascotStatus. */
    val mascotBus: MascotStatusBus get() = bus

    private val _state = MutableStateFlow(MascotStatusState())
    val state: StateFlow<MascotStatusState> = _state.asStateFlow()

    private val _greeting = MutableStateFlow(false)
    private var greetingExpireJob: Job? = null

    private companion object {
        const val GREETING_MS = 2400L
    }

    init {
        scope.launch {
            // Timed bus transitions (SLOW and terminal expiry) still arrive
            // asynchronously. Always read the bus's current value rather than
            // translating the collected argument, so a delayed collector can
            // never overwrite a newer synchronous command result.
            bus.state.collect { publishCurrentState() }
        }
    }

    fun begin(operation: MascotOperation): Long = bus.begin(operation.name).also {
        publishCurrentState()
    }

    fun success(token: Long) {
        bus.success(token)
        publishCurrentState()
    }

    fun error(token: Long) {
        bus.error(token)
        publishCurrentState()
    }

    fun cancel(token: Long) {
        bus.cancel(token)
        publishCurrentState()
    }

    fun greet() {
        if (_state.value.status != MascotStatus.IDLE) return
        greetingExpireJob?.cancel()
        _greeting.value = true
        publishCurrentState()
        greetingExpireJob = scope.launch {
            delay(GREETING_MS)
            _greeting.value = false
            publishCurrentState()
        }
    }

    /** Publishes command results to observable [state] before the method returns. */
    private fun publishCurrentState() {
        val busState = bus.state.value
        _state.value = MascotStatusState(
            status = when (busState.status) {
                com.maxmaster.materialmascot.live.MascotStatus.IDLE -> MascotStatus.IDLE
                com.maxmaster.materialmascot.live.MascotStatus.WORKING -> MascotStatus.WORKING
                com.maxmaster.materialmascot.live.MascotStatus.SLOW -> MascotStatus.SLOW
                com.maxmaster.materialmascot.live.MascotStatus.SUCCESS -> MascotStatus.SUCCESS
                com.maxmaster.materialmascot.live.MascotStatus.ERROR -> MascotStatus.ERROR
            },
            operation = busState.tag?.let { tag ->
                MascotOperation.entries.find { it.name == tag }
            },
            greeting = _greeting.value
        )
    }
}
