/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts

import com.skald.data.audiobook.WavHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveReaderTest {

    @Test
    fun `reads little endian mono pcm16`() {
        val pcm = byteArrayOf(0, 0, -1, 127, 0, -128)
        val reader = WaveReader.read(WavHeader.header(pcm.size.toLong(), 24_000) + pcm)

        assertEquals(24_000, reader.sampleRate)
        assertEquals(3, reader.samples.size)
        assertEquals(0f, reader.samples[0], 0.0001f)
        assertTrue(reader.samples[1] > 0.99f)
        assertEquals(-1f, reader.samples[2], 0.0001f)
    }

    @Test
    fun `downmixes stereo frames without dropping half the audio`() {
        val pcm = byteArrayOf(
            -1, 127, 0, -128, // +1, -1 => 0
            0, 64, 0, 64      // +0.5, +0.5 => +0.5
        )
        val header = WavHeader.header(pcm.size.toLong(), 16_000).also {
            put16(it, 22, 2)
            put32(it, 28, 16_000 * 4)
            put16(it, 32, 4)
        }
        val reader = WaveReader.read(header + pcm)

        assertEquals(2, reader.samples.size)
        assertEquals(0f, reader.samples[0], 0.0001f)
        assertEquals(0.5f, reader.samples[1], 0.001f)
    }

    @Test(expected = java.io.IOException::class)
    fun `rejects invalid reference instead of substituting a tone`() {
        WaveReader.read("not a wave".toByteArray())
    }

    private fun put16(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = value.toByte()
        bytes[offset + 1] = (value ushr 8).toByte()
    }

    private fun put32(bytes: ByteArray, offset: Int, value: Int) {
        repeat(4) { bytes[offset + it] = (value ushr (it * 8)).toByte() }
    }
}
