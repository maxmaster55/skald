package com.skald.data.source

import org.junit.Assert.assertEquals
import org.junit.Test

class SourceKeysTest {
    @Test(expected = MissingSourceKeyException::class)
    fun `missing key disables the source`() {
        SourceKeys.set("test_missing", "")
        SourceKeys.require("test_missing", "Test")
    }

    @Test
    fun `set key is returned trimmed`() {
        SourceKeys.set("test_set", "  abc ")
        assertEquals("abc", SourceKeys.require("test_set", "Test"))
    }
}
