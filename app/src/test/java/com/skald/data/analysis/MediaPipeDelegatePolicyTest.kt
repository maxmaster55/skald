/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.analysis

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaPipeDelegatePolicyTest {

    @Test
    fun background_analysis_loads_cpu_even_while_screen_is_interactive() {
        assertEquals(
            MediaPipeLoadAction.LOAD_CPU,
            mediaPipeLoadAction(cached = null, allowGpu = false, isInteractive = true)
        )
    }

    @Test
    fun cached_gpu_downgrades_before_screen_off_inference() {
        assertEquals(
            MediaPipeLoadAction.LOAD_CPU,
            mediaPipeLoadAction(
                cached = MediaPipeBackend.GPU,
                allowGpu = true,
                isInteractive = false
            )
        )
    }

    @Test
    fun cpu_remains_stable_after_unlock() {
        assertEquals(
            MediaPipeLoadAction.KEEP,
            mediaPipeLoadAction(
                cached = MediaPipeBackend.CPU,
                allowGpu = true,
                isInteractive = true
            )
        )
    }

    @Test
    fun first_interactive_load_benchmarks_cpu_and_gpu() {
        assertEquals(
            MediaPipeLoadAction.PROBE_CPU_AND_GPU,
            mediaPipeLoadAction(cached = null, allowGpu = true, isInteractive = true)
        )
    }
}
