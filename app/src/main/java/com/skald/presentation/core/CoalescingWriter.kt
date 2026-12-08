/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Runs a write effect for the latest submitted value only: once values stop arriving for
 * [quietMillis], or at once on [flush].
 *
 * States: Idle (nothing pending) · Pending(value, timer). `submit` → Pending (timer restarts);
 * timer fires or `flush` → Idle + one write of the newest value. Writes are serialized, so a
 * flushed newer value always lands after an older in-flight one.
 */
class CoalescingWriter<T : Any>(
    private val scope: CoroutineScope,
    private val quietMillis: Long,
    private val write: suspend (T) -> Unit
) {
    private val writeLock = Mutex()
    private var pending: T? = null
    private var timer: Job? = null

    fun submit(value: T) {
        synchronized(this) {
            pending = value
            timer?.cancel()
            timer = scope.launch {
                delay(quietMillis)
                writePending()
            }
        }
    }

    /** Writes the pending value now, if any. Call when the screen stops or is left. */
    suspend fun flush() {
        synchronized(this) {
            timer?.cancel()
            timer = null
        }
        writePending()
    }

    private suspend fun writePending() = writeLock.withLock {
        val value = synchronized(this) { pending.also { pending = null } } ?: return@withLock
        // Once taken the value must land; a newer submit cancelling the timer must not drop it.
        withContext(NonCancellable) { write(value) }
    }
}
