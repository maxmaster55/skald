/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.audiobook

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Writes a chapter as a 16-bit mono WAV file, the most widely playable format
 * that needs no third-party encoder.
 *
 * The engine hands us float PCM; we convert to 16-bit signed samples and stream
 * them to disk. The 44-byte WAV header is written up front with a placeholder
 * data size and patched by [finalize] once the chapter is done — a chapter is
 * never valid until finalize succeeds, and the caller only renames the file into
 * its final name after that, which is what keeps a half-written chapter from
 * ever being playable.
 */
class WavWriter(
    private val file: File,
    private val sampleRate: Int
) {

    private val output: BufferedOutputStream
    private var samplesWritten = 0L
    private var closed = false

    init {
        file.parentFile?.mkdirs()
        output = BufferedOutputStream(FileOutputStream(file))
        output.write(WavHeader.header(dataBytes = 0, sampleRate = sampleRate))
    }

    /** Convert [samples] to 16-bit PCM and append. */
    fun write(samples: FloatArray) {
        val shorts = ShortArray(samples.size)
        for (i in samples.indices) {
            val clamped = samples[i].coerceIn(-1f, 1f)
            shorts[i] = (clamped * Short.MAX_VALUE).toInt().toShort()
        }
        val bytes = ByteArray(shorts.size * 2)
        for (i in shorts.indices) {
            bytes[i * 2] = (shorts[i].toInt() and 0xFF).toByte()
            bytes[(i * 2) + 1] = ((shorts[i].toInt() shr 8) and 0xFF).toByte()
        }
        output.write(bytes)
        samplesWritten += samples.size.toLong()
    }

    /** Patch the header with the real data size and close. Returns duration in ms. */
    fun finalize(): Long {
        check(!closed) { "WavWriter already closed" }
        closed = true
        val dataBytes = samplesWritten * 2
        val header = WavHeader.header(dataBytes = dataBytes, sampleRate = sampleRate)
        output.flush()
        output.close()
        // Patch in place: the header is exactly the 44 bytes we reserved.
        java.io.RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header)
        }
        return samplesToMs(samplesWritten, sampleRate)
    }

    /** Close and remove the partial file. Called on cancel or failure. */
    fun abort() {
        if (closed) return
        closed = true
        runCatching { output.close() }
        file.delete()
    }

    private fun samplesToMs(samples: Long, rate: Int): Long =
        if (rate <= 0) 0 else samples * 1000L / rate
}

/** The 44-byte RIFF/WAVE header for 16-bit mono PCM. Pure, so it is testable. */
object WavHeader {

    const val HEADER_BYTES = 44
    const val BYTES_PER_SAMPLE = 2

    fun header(dataBytes: Long, sampleRate: Int): ByteArray {
        val byteRate = sampleRate * BYTES_PER_SAMPLE
        val blockAlign = BYTES_PER_SAMPLE
        val bytes = ByteArray(HEADER_BYTES)
        val chunkSize = 36L + dataBytes

        writeAscii(bytes, 0, "RIFF")
        writeInt32(bytes, 4, chunkSize)
        writeAscii(bytes, 8, "WAVE")
        writeAscii(bytes, 12, "fmt ")
        writeInt32(bytes, 16, 16L) // fmt chunk size
        writeInt16(bytes, 20, 1)   // PCM
        writeInt16(bytes, 22, 1)   // mono
        writeInt32(bytes, 24, sampleRate.toLong())
        writeInt32(bytes, 28, byteRate.toLong())
        writeInt16(bytes, 32, blockAlign)
        writeInt16(bytes, 34, 16)  // bits per sample
        writeAscii(bytes, 36, "data")
        writeInt32(bytes, 40, dataBytes)
        return bytes
    }

    private fun writeAscii(buffer: ByteArray, offset: Int, value: String) {
        value.forEachIndexed { i, c -> buffer[offset + i] = c.code.toByte() }
    }

    private fun writeInt16(buffer: ByteArray, offset: Int, value: Int) {
        buffer[offset] = (value and 0xFF).toByte()
        buffer[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun writeInt32(buffer: ByteArray, offset: Int, value: Long) {
        for (i in 0 until 4) {
            buffer[offset + i] = ((value shr (i * 8)) and 0xFF).toByte()
        }
    }
}