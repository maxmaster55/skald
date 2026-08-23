/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The catalog is assembled from generated tables and four hand-written group
 * files, so the failure mode is silent: [Map.plus] keeps the last entry for a
 * duplicated id, which drops a source without any error. These checks are what
 * notice.
 */
class SourceCatalogTest {

    @Test
    fun `every source id is unique`() {
        val ids = (SourceCatalog.all).map { it.id }
        val duplicates = ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        assertEquals("Duplicate source ids drop sources silently", emptySet<String>(), duplicates)
        assertEquals(ids.size, SourceCatalog.byId.size)
    }

    @Test
    fun `no source is missing its identity`() {
        SourceCatalog.all.forEach { source ->
            assertTrue("Blank id on [${source.name}]", source.id.isNotBlank())
            assertTrue("Blank name on [${source.id}]", source.name.isNotBlank())
        }
    }

    @Test
    fun `gutenberg leads the catalog`() {
        // The online screen defaults to the first registered source, so the
        // one that needs no scraping has to come first.
        assertEquals("gutenberg", SourceCatalog.all.first().id)
    }
}
