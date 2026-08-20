/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudiobookStorageTest {

    @Test
    fun chapterFilesUseZeroPaddedNames() {
        assertEquals("chapter-0000.wav", AudiobookStorage.chapterFileName(0))
        assertEquals("chapter-0003.wav", AudiobookStorage.chapterFileName(3))
        assertEquals("chapter-0123.wav", AudiobookStorage.chapterFileName(123))
        // Files sort lexicographically by these names, so padding matters.
        assertTrue(AudiobookStorage.chapterFileName(2) < AudiobookStorage.chapterFileName(10))
    }

    @Test
    fun tmpNamesAreDistinctFromFinalNames() {
        assertEquals("chapter-0003.wav.tmp", AudiobookStorage.tmpFileName(3))
        assertFalse(AudiobookStorage.tmpFileName(3).endsWith(".wav"))
    }

    @Test
    fun tmpPrefixAvoidsClippingWithFinalFiles() {
        // A stale .tmp for a completed chapter must never be mistaken for the
        // finished file during a resume.
        val finalName = AudiobookStorage.chapterFileName(7)
        val tmpName = AudiobookStorage.tmpFileName(7)
        assertTrue(tmpName.startsWith(finalName.removeSuffix(".wav")))
        assertTrue(tmpName.length > finalName.length)
    }
}