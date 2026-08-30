/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.compute

/** A piece of hardware an inference stack can be asked to run on. */
enum class Backend { CPU, NNAPI, GPU, XNNPACK }

/**
 * What happened when one backend was actually tried.
 *
 * [UNAVAILABLE] and [FAILED] are deliberately separate: a device that has no
 * OpenCL driver and a device whose driver rejected this particular model are
 * different problems, and collapsing them into "no GPU" is what makes an
 * accelerator setting impossible to debug.
 */
enum class TrialStatus { WON, SLOWER, FAILED, UNAVAILABLE }

/**
 * One backend's result, with the number behind it.
 *
 * [msPerOp] is null when the backend never ran, and is the only thing that
 * decides [TrialStatus.WON] — no backend is credited on reputation.
 */
data class BackendTrial(
    val backend: Backend,
    val msPerOp: Double?,
    val status: TrialStatus,
    val note: String = ""
)

/**
 * The measured truth about one job's hardware, as opposed to what it declared.
 *
 * This exists because every layer above it kept claiming acceleration it had
 * not verified — a settings screen that once read "Running on GPU" on a device
 * whose first model load crashed. A report is only produced by running the
 * work, so an empty list means "not tested yet", never "not supported".
 */
data class ComputeReport(
    val job: ComputeJob,
    val engineId: String,
    /** The inference stack, e.g. "llama.cpp", "TFLite", "MediaPipe". */
    val runtime: String,
    val trials: List<BackendTrial>,
    val chosen: Backend,
    val measuredAt: Long
) {
    val winner: BackendTrial? get() = trials.firstOrNull { it.status == TrialStatus.WON }

    /** True only when dedicated GPU/NPU hardware actually won on time. */
    val accelerated: Boolean get() = chosen == Backend.GPU || chosen == Backend.NNAPI

    /** Includes optimized CPU providers such as XNNPACK. */
    val optimized: Boolean get() = chosen != Backend.CPU

    /**
     * How much the winner beat the CPU by. Null when the CPU won, or when it was
     * never timed — a speed-up needs both numbers to mean anything.
     */
    val speedup: Double?
        get() {
            val cpu = trials.firstOrNull { it.backend == Backend.CPU }?.msPerOp ?: return null
            val best = winner?.msPerOp ?: return null
            return if (optimized && best > 0) cpu / best else null
        }
}

/** The jobs the app runs models for, named as the settings screen names them. */
enum class ComputeJob { SEARCH, CHARACTERS, QUESTIONS, SPEECH }
