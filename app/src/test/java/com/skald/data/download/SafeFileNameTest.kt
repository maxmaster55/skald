package com.skald.data.download

import org.junit.Assert.assertEquals
import org.junit.Test

class SafeFileNameTest {
    @Test
    fun `dot-only names cannot address a parent directory`() {
        assertEquals("book", safeFileName(".."))
        assertEquals("book", safeFileName("."))
        assertEquals("book", safeFileName("..."))
    }

    @Test
    fun `separators and unsafe characters are replaced`() {
        assertEquals(".._etc_passwd", safeFileName("../etc/passwd"))
        assertEquals("a_b", safeFileName("a/b"))
        assertEquals("book", safeFileName(""))
    }

    @Test
    fun `normal ids are kept`() {
        assertEquals("novel-123.4_x", safeFileName("novel-123.4_x"))
    }
}
