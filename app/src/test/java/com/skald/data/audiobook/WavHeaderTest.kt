/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WavHeaderTest {

    @Test
    fun headerIsFortyFourBytesPcm16Mono() {
        val header = WavHeader.header(dataBytes = 96_000, sampleRate = 24_000)
        assertEquals(44, header.size)
        assertEquals("RIFF", ascii(header, 0, 4))
        assertEquals("WAVE", ascii(header, 8, 4))
        assertEquals("fmt ", ascii(header, 12, 4))
        assertEquals("data", ascii(header, 36, 4))
        assertEquals(1, int16le(header, 20)) // PCM
        assertEquals(1, int16le(header, 22)) // mono
        assertEquals(24_000, int32le(header, 24))
        assertEquals(16, int16le(header, 34)) // bits per sample
    }

    @Test
    fun headerCarriesDataSizeAndSampleRate() {
        val dataBytes = 1000L * 2
        val header = WavHeader.header(dataBytes = dataBytes, sampleRate = 16_000)
        // RIFF chunk size = 36 + data.
        assertEquals(36 + dataBytes, int32le(header, 4))
        assertEquals(dataBytes, int32le(header, 40))
        assertEquals(16_000 * 2, int32le(header, 28)) // byte rate
    }

    @Test
    fun writerPublishesParseableWav() {
        val file = File.createTempFile("chapter", ".wav")
        try {
            val writer = WavWriter(file, sampleRate = 24_000)
            writer.write(FloatArray(128) { i -> ((i % 100) - 50) / 50f })
            writer.write(floatArrayOf(0f, 1f, -1f))
            val durationMs = writer.finalize()

            val bytes = file.readBytes()
            // 44-byte header + (128 + 3) samples * 2 bytes.
            assertEquals(44L + 131 * 2L, bytes.size.toLong())
            assertEquals(131L * 1000 / 24_000, durationMs)
            assertEquals("RIFF", ascii(bytes, 0, 4))
            assertEquals(36L + 131 * 2L, int32le(bytes, 4))
            assertEquals(131L * 2, int32le(bytes, 40))
        } finally {
            file.delete()
        }
    }

    @Test
    fun headerIsPatchedOverTheReservedSpace() {
        val file = File.createTempFile("chapter", ".wav")
        try {
            val writer = WavWriter(file, sampleRate = 8_000)
            writer.write(FloatArray(10))
            writer.finalize()

            val bytes = file.readBytes()
            // First 44 bytes are the header, immediately followed by PCM.
            assertEquals(8_000, int32le(bytes, 24))
            assertTrue(bytes.size == 44 + 10 * 2)
        } finally {
            file.delete()
        }
    }

    @Test
    fun samplesSurviveTheFloatToShortRoundTrip() {
        val file = File.createTempFile("chapter", ".wav")
        try {
            val writer = WavWriter(file, sampleRate = 16_000)
            writer.write(FloatArray(64) { 0.5f })
            writer.finalize()

            val bytes = file.readBytes()
            val pcm = bytes.copyOfRange(44, bytes.size)
            for (i in pcm.indices step 2) {
                val sample = int16le(pcm, i)
                // 0.5f * Short.MAX_VALUE == 16383 (short.MAX_VALUE/2, one short of 16384).
                assertEquals(16_383, sample)
            }
        } finally {
            file.delete()
        }
    }

    private fun ascii(bytes: ByteArray, offset: Int, length: Int): String =
        String(bytes, offset, length, Charsets.US_ASCII)

    private fun int16le(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun int32le(bytes: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0 until 4) {
            value = value or ((bytes[offset + i].toLong() and 0xFF) shl (i * 8))
        }
        return value
    }
}