package com.skald.data.tts

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineOwnershipTest {

    private val loaded = mutableSetOf<String>()
    private val ownership = EngineOwnership<String> { loaded.remove(it) }

    private fun loader(id: String): suspend () -> Result<String> = {
        loaded.add(id)
        Result.success(id)
    }

    @Test
    fun previewWhileNarratingKeepsNarrationsEngineLoaded() = runBlocking {
        val narration = ownership.lease("narration-voice", loader("narration-voice")).getOrThrow()
        ownership.load("preview-voice", loader("preview-voice")).getOrThrow()
        assertTrue("narration-voice" in loaded)
        assertTrue("preview-voice" in loaded)
        narration.close()
    }

    @Test
    fun anUnleasedEngineIsReleasedByTheNextLoad() = runBlocking {
        ownership.load("a", loader("a"))
        ownership.load("b", loader("b"))
        assertEquals(setOf("b"), loaded)
    }

    @Test
    fun closingTheLeaseLetsTheNextLoadReleaseIt() = runBlocking {
        val lease = ownership.lease("a", loader("a")).getOrThrow()
        lease.close()
        lease.close()
        ownership.load("b", loader("b"))
        assertEquals(setOf("b"), loaded)
    }

    @Test
    fun releaseIfUnusedRefusesALeasedEngine() = runBlocking {
        val lease = ownership.lease("a", loader("a")).getOrThrow()
        assertFalse(ownership.releaseIfUnused("a"))
        assertTrue("a" in loaded)
        lease.close()
        assertTrue(ownership.releaseIfUnused("a"))
        assertFalse("a" in loaded)
    }

    @Test
    fun probeSeesWhichEnginesAreInUse() = runBlocking {
        val lease = ownership.lease("a", loader("a")).getOrThrow()
        val seen = ownership.exclusive { inUse -> listOf("a", "b").filter(inUse) }
        assertEquals(listOf("a"), seen)
        lease.close()
    }

    @Test
    fun twoLeasesOnOneEngineNeedBothClosed() = runBlocking {
        val first = ownership.lease("a", loader("a")).getOrThrow()
        val second = ownership.lease("a", loader("a")).getOrThrow()
        first.close()
        ownership.load("b", loader("b"))
        assertTrue("a" in loaded)
        second.close()
    }
}
