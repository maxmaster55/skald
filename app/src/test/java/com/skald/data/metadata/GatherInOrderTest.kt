/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.metadata

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parallel cover search: order kept, one bad provider never sinks the rest. */
class GatherInOrderTest {

    @Test
    fun `results keep provider order even when later providers finish first`() = runTest {
        val result = gatherInOrder(
            { delay(300); listOf("ol") },
            { delay(100); listOf("anilist-1", "anilist-2") },
            { delay(10); listOf("ranobe") },
            { listOf("webnovel") }
        )
        assertEquals(listOf("ol", "anilist-1", "anilist-2", "ranobe", "webnovel"), result)
    }

    @Test
    fun `providers run in parallel`() = runTest {
        gatherInOrder({ delay(1_000); listOf(1) }, { delay(1_000); listOf(2) }, { delay(1_000); listOf(3) })
        assertTrue("took ${currentTime}ms of virtual time", currentTime < 2_000)
    }

    @Test
    fun `a throwing provider yields nothing and siblings still answer`() = runTest {
        val sibling = CompletableDeferred<Unit>()
        val result = gatherInOrder(
            { error("boom") },
            { delay(50); sibling.complete(Unit); listOf("b") }
        )
        assertEquals(listOf("b"), result)
        assertTrue(sibling.isCompleted)
    }

    @Test
    fun `a hung provider is cut off at the timeout`() = runTest {
        val result = gatherInOrder(
            { awaitCancellation() },
            { listOf("fast") },
            timeoutMs = 5_000
        )
        assertEquals(listOf("fast"), result)
        assertTrue(currentTime in 5_000..5_100)
    }
}
