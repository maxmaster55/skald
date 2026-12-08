package com.skald.domain.audiobook

import com.skald.domain.audiobook.PlanCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlanCacheTest {
    @Test
    fun `same book and content plans once`() {
        val cache = PlanCache<String>()
        var runs = 0
        repeat(3) { cache.getOrPut(1, 42) { runs++; "plan" } }
        assertEquals(1, runs)
    }

    @Test
    fun `edited text plans afresh and drops the stale plan`() {
        val cache = PlanCache<String>()
        cache.put(1, 42, "old")
        assertEquals("new", cache.getOrPut(1, 43) { "new" })
        assertNull(cache.get(1, 42))
    }

    @Test
    fun `least recently used book is evicted`() {
        val cache = PlanCache<String>(capacity = 2)
        cache.put(1, 1, "a"); cache.put(2, 2, "b")
        cache.get(1, 1)
        cache.put(3, 3, "c")
        assertNull(cache.get(2, 2))
        assertEquals("a", cache.get(1, 1))
    }
}
