/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import com.skald.domain.audiobook.AudiobookProgress
import com.skald.domain.audiobook.AudiobookStatus
import com.skald.domain.tts.narration.Gender
import com.skald.domain.tts.narration.GenderInferrer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AudiobookRemainingAuditTest {

    @Test
    fun `pcm16 is little endian and clamped`() {
        val bytes = pcm16(floatArrayOf(0f, 1f, -1f, 2f))
        val expected = byteArrayOf(0, 0, 0xFF.toByte(), 0x7F, 0x01, 0x80.toByte(), 0xFF.toByte(), 0x7F)
        assertArrayEquals(expected, bytes)
    }

    private fun progress(fraction: Float, chapter: Int = 0) = AudiobookProgress(
        bookId = 1,
        status = AudiobookStatus.GENERATING,
        completedChapters = 0,
        chapterCount = 3,
        currentChapter = chapter,
        fraction = fraction
    )

    @Test
    fun `notification key ignores sub-percent progress`() {
        assertEquals(
            AudiobookNotificationKey.of(progress(0.101f)),
            AudiobookNotificationKey.of(progress(0.105f))
        )
        assertNotEquals(
            AudiobookNotificationKey.of(progress(0.10f)),
            AudiobookNotificationKey.of(progress(0.20f))
        )
        assertNotEquals(
            AudiobookNotificationKey.of(progress(0.10f, chapter = 0)),
            AudiobookNotificationKey.of(progress(0.10f, chapter = 1))
        )
    }

    @Test
    fun `gazetteer reads the first name`() {
        assertEquals(Gender.FEMALE, GenderInferrer().infer("Elizabeth Bennet", ""))
        assertEquals(Gender.MALE, GenderInferrer().infer("John Smith", ""))
    }
}
