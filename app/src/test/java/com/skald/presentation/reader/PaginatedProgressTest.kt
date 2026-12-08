/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.presentation.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Paginated mode never lays the reader's list out, so progress used to stay frozen.
 * It is now `index / lastIndex` straight from the pager's index.
 */
class PaginatedProgressTest {

    private fun progress(index: Int, lastIndex: Int) = ReaderModel.paginatedProgress(index, lastIndex)

    @Test
    fun `progress advances with the page index`() {
        assertEquals(0f, progress(0, 100), 0f)
        assertEquals(0.25f, progress(25, 100), 1e-6f)
        assertEquals(0.5f, progress(50, 100), 1e-6f)
    }

    @Test
    fun `last block and beyond read as finished`() {
        assertEquals(1f, progress(100, 100), 0f)
        assertEquals(1f, progress(140, 100), 0f)
    }

    @Test
    fun `degenerate books never produce NaN`() {
        assertEquals(0f, progress(0, 0), 0f)
        assertEquals(0f, progress(3, -1), 0f)
        assertEquals(0f, progress(-5, 10), 0f)
    }

    @Test
    fun `ten page turns move progress forward`() {
        val lastIndex = 400
        val seen = (1..10).map { page -> progress(page * 12, lastIndex) }
        seen.zipWithNext().forEach { (a, b) -> assertTrue(b > a) }
        assertTrue(seen.last() > 0f)
    }
}
