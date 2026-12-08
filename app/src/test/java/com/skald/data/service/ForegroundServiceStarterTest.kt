package com.skald.data.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundServiceStarterTest {

    @Test
    fun `successful start reports true and no refusal`() {
        var refused: RuntimeException? = null
        assertTrue(ForegroundServiceStarter.attempt({}) { refused = it })
        assertEquals(null, refused)
    }

    @Test
    fun `background start refusal is reported`() {
        val failure = IllegalStateException("not allowed")
        var refused: RuntimeException? = null
        assertFalse(ForegroundServiceStarter.attempt({ throw failure }) { refused = it })
        assertEquals(failure, refused)
    }

    @Test
    fun `missing permission is reported`() {
        var refused: RuntimeException? = null
        assertFalse(ForegroundServiceStarter.attempt({ throw SecurityException("no") }) { refused = it })
        assertTrue(refused is SecurityException)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `unrelated failure propagates`() {
        ForegroundServiceStarter.attempt({ throw IllegalArgumentException("bug") }) {}
    }
}
