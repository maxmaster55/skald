/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.compute

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComputeReportsTest {

    /**
     * llama.cpp reports have nothing to race, so every backend is marked
     * unavailable — including CPU, which is still what actually runs. The
     * chosen backend's own trial must never render as UNAVAILABLE, or every
     * row on the card reads that way and a working model looks dead.
     */
    @Test
    fun `chosen backend never reports as unavailable even when it carries an explanatory note`() {
        val report = ComputeReports.from(
            job = ComputeJob.SEARCH,
            engineId = "bge-small-en-v1.5-q8",
            runtime = "llama.cpp",
            timings = emptyMap(),
            unavailable = mapOf(
                Backend.CPU to "Running — llama.cpp offers no alternative to race it against",
                Backend.NNAPI to "llama.cpp has no NNAPI backend",
                Backend.GPU to "No GPU backend registered"
            )
        )

        assertEquals(Backend.CPU, report.chosen)
        val cpuTrial = report.trials.first { it.backend == Backend.CPU }
        assertEquals(TrialStatus.WON, cpuTrial.status)
        assertEquals("Running — llama.cpp offers no alternative to race it against", cpuTrial.note)

        val nnapiTrial = report.trials.first { it.backend == Backend.NNAPI }
        assertEquals(TrialStatus.UNAVAILABLE, nnapiTrial.status)
        val gpuTrial = report.trials.first { it.backend == Backend.GPU }
        assertEquals(TrialStatus.UNAVAILABLE, gpuTrial.status)
    }

    /** A backend that genuinely won a real race still reports WON with its time. */
    @Test
    fun `a measured winner still reports its time`() {
        val report = ComputeReports.from(
            job = ComputeJob.SEARCH,
            engineId = "minilm-l6-v2-tflite-fp16",
            runtime = "TFLite",
            timings = mapOf(
                Backend.CPU to Result.success(866.0),
                Backend.GPU to Result.success(107.0)
            )
        )

        assertEquals(Backend.GPU, report.chosen)
        val gpuTrial = report.trials.first { it.backend == Backend.GPU }
        assertEquals(TrialStatus.WON, gpuTrial.status)
        assertEquals(107.0, gpuTrial.msPerOp)
        assertTrue(report.accelerated)
    }

    @Test
    fun `xnnpack speedup is optimization but not hardware acceleration`() {
        val report = ComputeReports.from(
            job = ComputeJob.SPEECH,
            engineId = "Piper",
            runtime = "ONNX Runtime",
            timings = mapOf(
                Backend.CPU to Result.success(100.0),
                Backend.XNNPACK to Result.success(70.0)
            )
        )

        assertEquals(Backend.XNNPACK, report.chosen)
        assertFalse(report.accelerated)
        assertTrue(report.optimized)
        assertEquals(100.0 / 70.0, report.speedup!!, 0.0001)
    }

    @Test
    fun `noise does not select a silently falling back accelerator`() {
        val report = ComputeReports.from(
            job = ComputeJob.SPEECH,
            engineId = "Matcha",
            runtime = "ONNX Runtime",
            timings = mapOf(
                Backend.CPU to Result.success(100.0),
                Backend.NNAPI to Result.success(97.0)
            )
        )

        assertEquals(Backend.CPU, report.chosen)
        assertFalse(report.accelerated)
    }
}
