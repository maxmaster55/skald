package com.skald.core.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.cancellation.CancellationException

class CoroutineHelpersTest {

    @Test
    fun `success is wrapped`() {
        assertEquals(3, suspendRunCatching { 3 }.getOrThrow())
    }

    @Test
    fun `failure is wrapped`() {
        assertTrue(suspendRunCatching { error("x") }.exceptionOrNull() is IllegalStateException)
    }

    @Test(expected = CancellationException::class)
    fun `cancellation is rethrown`() {
        suspendRunCatching { throw CancellationException("stop") }
    }
}
