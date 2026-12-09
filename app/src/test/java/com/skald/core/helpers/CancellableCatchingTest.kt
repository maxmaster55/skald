/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.core.helpers

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class CancellableCatchingTest {

    @Test
    fun `failures become results`() {
        val result = cancellableCatching<Int> { throw IOException("down") }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals(3, cancellableCatching { 3 }.getOrNull())
    }

    @Test(expected = CancellationException::class)
    fun `cancellation is rethrown, not swallowed`() {
        cancellableCatching<Int> { throw CancellationException("stopped") }
    }
}
