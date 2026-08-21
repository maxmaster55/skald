/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.mascot

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** A real operation state shown by the app-wide reading companion. */
enum class MascotStatus { IDLE, WORKING, SLOW, SUCCESS, ERROR }

enum class MascotOperation { CHAT, ANALYSIS, AUDIOBOOK, MODEL_DOWNLOAD, NARRATION, HARDWARE_TEST }

data class MascotStatusState(
    val status: MascotStatus = MascotStatus.IDLE,
    val operation: MascotOperation? = null
)

/**
 * Process-wide status bus for work that can outlive a screen.
 *
 * Callers receive a token from [begin] and must finish it when their real work
 * completes. Multiple operations are reference-counted, so one short job cannot
 * hide another job that is still running. Long work becomes [MascotStatus.SLOW]
 * after [SLOW_AFTER_MS], while terminal states are deliberately transient.
 */
@Singleton
class MascotStatusController @Inject constructor() {
    private data class Operation(
        val kind: MascotOperation,
        val startedAt: Long,
        var status: MascotStatus = MascotStatus.WORKING,
        var endedAt: Long? = null
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private val operations = LinkedHashMap<Long, Operation>()
    private val timers = mutableMapOf<Long, Job>()
    private var nextToken = 0L
    private val _state = MutableStateFlow(MascotStatusState())
    val state: StateFlow<MascotStatusState> = _state.asStateFlow()

    fun begin(operation: MascotOperation): Long = synchronized(lock) {
        val token = ++nextToken
        operations[token] = Operation(operation, System.currentTimeMillis())
        timers[token] = scope.launch {
            delay(SLOW_AFTER_MS)
            synchronized(lock) {
                val current = operations[token]
                if (current?.status == MascotStatus.WORKING) {
                    current.status = MascotStatus.SLOW
                    publishLocked()
                }
            }
        }
        publishLocked()
        token
    }

    fun success(token: Long) = finish(token, MascotStatus.SUCCESS)

    fun error(token: Long) = finish(token, MascotStatus.ERROR)

    /** User cancellation is not an error and returns to idle when appropriate. */
    fun cancel(token: Long) = synchronized(lock) {
        operations.remove(token) ?: return@synchronized
        timers.remove(token)?.cancel()
        publishLocked()
    }

    private fun finish(token: Long, terminal: MascotStatus) {
        synchronized(lock) {
            val operation = operations[token] ?: return
            operation.status = terminal
            operation.endedAt = System.currentTimeMillis()
            timers.remove(token)?.cancel()
            timers[token] = scope.launch {
                delay(TERMINAL_MS)
                synchronized(lock) {
                    if (operations[token]?.status == terminal) {
                        operations.remove(token)
                        timers.remove(token)
                        publishLocked()
                    }
                }
            }
            publishLocked()
        }
    }

    /** ERROR > SUCCESS > SLOW > WORKING > IDLE, with newest work winning ties. */
    private fun publishLocked() {
        val chosen = operations.entries
            .map { it.key to it.value }
            .sortedWith(
                compareByDescending<Pair<Long, Operation>> { priority(it.second.status) }
                    .thenByDescending { it.second.endedAt ?: it.second.startedAt }
            )
            .firstOrNull()?.second
        _state.value = chosen?.let { MascotStatusState(it.status, it.kind) }
            ?: MascotStatusState()
    }

    private fun priority(status: MascotStatus): Int = when (status) {
        MascotStatus.ERROR -> 5
        MascotStatus.SUCCESS -> 4
        MascotStatus.SLOW -> 3
        MascotStatus.WORKING -> 2
        MascotStatus.IDLE -> 1
    }

    private companion object {
        const val SLOW_AFTER_MS = 10_000L
        const val TERMINAL_MS = 3_500L
    }
}
