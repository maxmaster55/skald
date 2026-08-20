/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.domain.analysis

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VectorsTest {

    @Test
    fun `toBytes and fromBytes round-trip a vector`() {
        val original = floatArrayOf(0.1f, -0.5f, 1f, 0f, 3.14f, -2.718f)
        val restored = Vectors.fromBytes(Vectors.toBytes(original))
        assertArrayEquals(original, restored, 0f)
    }

    @Test
    fun `round-trip preserves dimension for a larger vector`() {
        val original = FloatArray(768) { (it - 384) / 1000f }
        val restored = Vectors.fromBytes(Vectors.toBytes(original))
        assertEquals(768, restored.size)
        assertArrayEquals(original, restored, 0f)
    }

    @Test
    fun `toBytes writes little-endian float32`() {
        // 1.0f in little-endian IEEE-754 is 00 00 80 3F.
        val bytes = Vectors.toBytes(floatArrayOf(1f))
        assertEquals(4, bytes.size)
        assertArrayEquals(byteArrayOf(0x00, 0x00, 0x80.toByte(), 0x3F), bytes)
    }

    @Test
    fun `cosine is a dot product of unit vectors`() {
        val a = Vectors.normalise(floatArrayOf(1f, 2f, 3f))
        val b = Vectors.normalise(floatArrayOf(2f, -1f, 0.5f))
        val expected = (1f * 2f + 2f * -1f + 3f * 0.5f) / (kotlin.math.sqrt(14f) * kotlin.math.sqrt(5.25f))
        assertEquals(expected, Vectors.cosine(a, b), 1e-5f)
    }

    @Test
    fun `cosine of a vector with itself is one`() {
        val v = Vectors.normalise(floatArrayOf(3f, -4f, 0.1f))
        assertEquals(1f, Vectors.cosine(v, v), 1e-6f)
    }

    @Test
    fun `cosine of orthogonal vectors is zero`() {
        assertEquals(0f, Vectors.cosine(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 1e-6f)
    }

    @Test
    fun `cosine of mismatched dimensions is zero`() {
        assertEquals(0f, Vectors.cosine(floatArrayOf(1f, 0f), floatArrayOf(1f)), 1e-6f)
    }

    @Test
    fun `normalise makes a unit vector`() {
        val v = Vectors.normalise(floatArrayOf(3f, 4f))
        assertEquals(1f, kotlin.math.sqrt(v[0] * v[0] + v[1] * v[1]), 1e-6f)
        assertEquals(0.6f, v[0], 1e-6f)
        assertEquals(0.8f, v[1], 1e-6f)
    }

    @Test
    fun `normalise of a zero vector is unchanged`() {
        val zero = floatArrayOf(0f, 0f, 0f)
        val out = Vectors.normalise(zero)
        assertTrue(out.all { it == 0f })
    }
}
