/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.tts.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

/**
 * A point in the narration that survives a change of speed: an utterance, and how
 * far into it in frames as they would be at 1.0x. Engines stretch speech by
 * 1/speed, so the same words sit at [unitSpeedFrames] / speed in any render.
 */
internal data class SpeechPosition(val index: Int, val unitSpeedFrames: Long) {

    /** Frames of [index] to skip when it is rendered at [speed]. */
    fun framesAt(speed: Float): Long = (unitSpeedFrames / speed).roundToLong()

    /** The point being heard in a track that began here and was rendered at [speed]. */
    fun heard(audibleIndex: Int, framesIntoAudible: Long, speed: Float): SpeechPosition {
        val heardFrames = (framesIntoAudible * speed).roundToLong()
        return when {
            // The track has not played a frame yet: the listener is still where it began.
            audibleIndex < 0 -> this
            audibleIndex == index -> copy(unitSpeedFrames = unitSpeedFrames + heardFrames)
            else -> SpeechPosition(audibleIndex, heardFrames)
        }
    }
}

/**
 * Drops the first [skipFrames] samples of an utterance as the engine streams it.
 * Playback starts at the quietest [blockFrames] block within [lookbackFrames]
 * before that point, so it resumes between words instead of mid-syllable.
 */
internal class ResumeTrim(
    private val skipFrames: Long,
    lookbackFrames: Int,
    private val blockFrames: Int
) {
    private val lookbackStart = (skipFrames - lookbackFrames).coerceAtLeast(0L)
    private val lookback = FloatArray((skipFrames - lookbackStart).toInt())
    private var consumed = 0L

    /** The part of [chunk] to play; empty while still skipping. */
    fun trim(chunk: FloatArray): FloatArray {
        val chunkStart = consumed
        consumed += chunk.size
        if (chunkStart >= skipFrames) return chunk

        val from = maxOf(chunkStart, lookbackStart)
        val to = minOf(consumed, skipFrames)
        if (from < to) {
            chunk.copyInto(
                lookback,
                destinationOffset = (from - lookbackStart).toInt(),
                startIndex = (from - chunkStart).toInt(),
                endIndex = (to - chunkStart).toInt()
            )
        }
        if (consumed < skipFrames) return FloatArray(0)

        val resumeAt = quietestBlockStart()
        return lookback.copyOfRange(resumeAt, lookback.size) +
            chunk.copyOfRange((skipFrames - chunkStart).toInt(), chunk.size)
    }

    private fun quietestBlockStart(): Int {
        var best = 0
        var bestEnergy = Double.MAX_VALUE
        var start = 0
        while (start + blockFrames <= lookback.size) {
            var energy = 0.0
            for (k in start until start + blockFrames) energy += lookback[k] * lookback[k]
            // Ties go to the later block: the less repeated, the better.
            if (energy <= bestEnergy) {
                bestEnergy = energy
                best = start
            }
            start += blockFrames
        }
        return best
    }
}

/**
 * Runs [action] once per burst of [request] calls: requests made while one is
 * settling fold into it, so dragging a slider re-renders once, at its last value.
 */
internal class SettledAction(
    scope: CoroutineScope,
    private val settleMs: Long,
    private val action: suspend () -> Unit
) {
    private val requests = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            for (request in requests) {
                delay(settleMs)
                requests.tryReceive()
                action()
            }
        }
    }

    fun request() {
        requests.trySend(Unit)
    }
}
