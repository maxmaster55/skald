/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoalescingWriterTest {

    @Test
    fun `ten slider events in a burst produce one write of the last value`() = runTest {
        val writes = mutableListOf<Int>()
        val writer = CoalescingWriter<Int>(this, quietMillis = 1_000) { writes += it }

        repeat(10) { frame ->
            writer.submit(frame)
            advanceTimeBy(16)
        }
        assertEquals(emptyList<Int>(), writes)

        advanceUntilIdle()
        assertEquals(listOf(9), writes)
    }

    @Test
    fun `flush writes the pending value at once and cancels the timer`() = runTest {
        val writes = mutableListOf<Int>()
        val writer = CoalescingWriter<Int>(this, quietMillis = 1_000) { writes += it }

        writer.submit(1)
        writer.submit(2)
        writer.flush()
        assertEquals(listOf(2), writes)

        advanceUntilIdle()
        assertEquals(listOf(2), writes)
    }

    @Test
    fun `flush with nothing pending writes nothing`() = runTest {
        val writes = mutableListOf<Int>()
        val writer = CoalescingWriter<Int>(this, quietMillis = 1_000) { writes += it }

        writer.flush()
        advanceUntilIdle()
        assertEquals(emptyList<Int>(), writes)
    }

    @Test
    fun `positions that settle separately are each written`() = runTest {
        val writes = mutableListOf<Int>()
        val writer = CoalescingWriter<Int>(this, quietMillis = 1_000) { writes += it }

        writer.submit(1)
        advanceTimeBy(1_001)
        runCurrent()
        writer.submit(2)
        advanceUntilIdle()
        assertEquals(listOf(1, 2), writes)
    }
}
