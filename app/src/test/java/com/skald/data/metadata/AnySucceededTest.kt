package com.skald.data.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

class AnySucceededTest {

    @Test
    fun `all sources failing is a failure, not an empty list`() {
        val result = anySucceeded(listOf(Result.failure(IOException("a")), Result.failure(IOException("b")))) {}
        assertTrue(result.exceptionOrNull() is IOException)
    }

    @Test
    fun `one answering source is enough`() {
        val result = anySucceeded(listOf(Result.failure(IOException("a")), Result.success(emptyList()))) {}
        assertEquals(emptyList<BookCandidate>(), result.getOrThrow())
    }

    @Test(expected = CancellationException::class)
    fun `cancellation is rethrown`() {
        anySucceeded(listOf(Result.failure(CancellationException("stop")))) {}
    }
}
