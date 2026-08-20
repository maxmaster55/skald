/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.audiobook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudiobookMathTest {

    @Test
    fun estimateDurationScalesWithCharacters() {
        val shortBook = AudiobookMath.estimateDurationMs(1_000)
        val longBook = AudiobookMath.estimateDurationMs(10_000)
        assertEquals(10.0, longBook.toDouble() / shortBook, 0.001)
    }

    @Test
    fun estimateDurationIsZeroForEmptyBook() {
        assertEquals(0L, AudiobookMath.estimateDurationMs(0))
    }

    @Test
    fun estimateBytesScalesWithDurationAndSampleRate() {
        val at12k = AudiobookMath.estimateBytes(AudiobookMath.estimateDurationMs(5_000), 12_000)
        val at24k = AudiobookMath.estimateBytes(AudiobookMath.estimateDurationMs(5_000), 24_000)
        assertEquals(2.0, at24k.toDouble() / at12k, 0.001)
    }

    @Test
    fun samplesToDurationIsInverseOfSampleRate() {
        val duration = 4_000L // ms
        val samples = duration * 24_000 / 1_000
        assertEquals(duration, AudiobookMath.samplesToDurationMs(samples, 24_000))
    }

    @Test
    fun fractionClampsToUnitInterval() {
        assertEquals(0.0f, AudiobookMath.fraction(0, 100), 0.001f)
        assertEquals(0.5f, AudiobookMath.fraction(50, 100), 0.001f)
        assertEquals(1.0f, AudiobookMath.fraction(100, 100), 0.001f)
        assertEquals(1.0f, AudiobookMath.fraction(150, 100), 0.001f)
        assertEquals(0.0f, AudiobookMath.fraction(0, 0), 0.001f)
    }

    @Test
    fun formatBytesUsesHumanUnits() {
        assertEquals("0 B", AudiobookMath.formatBytes(0))
        assertEquals("512 B", AudiobookMath.formatBytes(512))
        assertEquals("1.5 KB", AudiobookMath.formatBytes(1_536))
        assertEquals("1.0 MB", AudiobookMath.formatBytes(1_048_576))
        assertEquals("1.0 GB", AudiobookMath.formatBytes(1_000_000_000))
    }

    @Test
    fun formatBytesNeverReturnsNegativeSizes() {
        assertTrue(AudiobookMath.formatBytes(-1).contains("0"))
    }
}