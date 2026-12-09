/*
 * Skald — Play reads chapter titles from generation's rows only when every row has one.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import com.skald.data.local.dto.AudiobookChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoredChapterTitlesTest {

    private fun row(index: Int, title: String?) = AudiobookChapterEntity(
        audiobookId = 1,
        chapterId = index.toLong(),
        chapterIndex = index,
        outputUri = null,
        durationMs = 0,
        status = "COMPLETE",
        error = null,
        updatedAt = 0,
        title = title
    )

    @Test
    fun `titles come back in chapter order`() {
        assertEquals(
            listOf("One", "Two", ""),
            storedChapterTitles(listOf(row(1, "Two"), row(0, "One"), row(2, "")))
        )
    }

    @Test
    fun `no rows means nothing stored`() {
        assertNull(storedChapterTitles(emptyList()))
    }

    @Test
    fun `a row from before v26 sends Play back to the planner`() {
        assertNull(storedChapterTitles(listOf(row(0, "One"), row(1, null))))
    }
}
