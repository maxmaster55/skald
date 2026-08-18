/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.llm

/**
 * JNI bridge to the vendored llama.cpp build (libskald_llama.so).
 *
 * The native side owns a llama_model + llama_context per [nativeInit] handle and
 * exposes a single blocking generate call, which is enough for the deep scan and
 * the on-device QA feature. Threading is the caller's job: keep one handle per
 * consumer and serialise generation on it, exactly as the MediaPipe engine it
 * replaced required.
 */
object LlamaJni {

    private const val TAG = "LlamaJni"

    /**
     * True when the native library is present for this device. Only arm64-v8a
     * builds ship it; callers must gate on this before touching any native
     * method, since loading a missing .so throws an UnsatisfiedLinkError.
     */
    val available: Boolean by lazy {
        runCatching {
            System.loadLibrary("skald_llama")
            android.util.Log.i(TAG, "loaded libskald_llama.so, system: ${nativeSystemInfo()}")
        }.onFailure {
            android.util.Log.e(TAG, "failed to load libskald_llama.so: ${it.message}")
        }.isSuccess
    }

    /**
     * Load [modelPath] and create a context.
     *
     * @return an opaque handle, or 0 when the model failed to load (the native
     *   side retries on CPU when GPU offload is unavailable).
     */
    external fun nativeInit(
        modelPath: String,
        nCtx: Int,
        nGpuLayers: Int,
        nThreads: Int,
        seed: Long
    ): Long

    /** Run a single greedy pass over [prompt], stopping at EOG or [nPredict]. */
    external fun nativeGenerate(handle: Long, prompt: String, nPredict: Int): ByteArray

    /** Short backend description for logs (e.g. "Vulkan" vs "CPU"). */
    external fun nativeSystemInfo(): String

    /** One "name\tdescription" per registered compute device. */
    external fun nativeBackendInfo(): String

    /** Release the model and context behind [handle]. Safe to call with 0. */
    external fun nativeFree(handle: Long)
}

/** A compute device ggml registered at startup. */
data class ComputeDevice(val name: String, val description: String) {
    /**
     * ggml names its CPU backend exactly "CPU"; anything else is an accelerator
     * (Vulkan0, Metal, CUDA0...). Matching on the name is what the backend
     * registry itself does, so it stays right as backends are added.
     */
    val isAccelerator: Boolean get() = !name.equals("CPU", ignoreCase = true)
}

/**
 * Which devices the native runtime actually registered.
 *
 * Empty when the .so could not be loaded at all. A list containing only CPU
 * means every GPU backend compiled into the library was rejected at init — on
 * Android that is usually a device exposing Vulkan 1.1 against ggml's 1.2
 * requirement, which fails silently and leaves inference on the CPU.
 */
fun LlamaJni.computeDevices(): List<ComputeDevice> {
    if (!available) return emptyList()
    return runCatching { nativeBackendInfo() }
        .getOrDefault("")
        .lineSequence()
        .filter { it.isNotBlank() }
        .map { line ->
            val parts = line.split('\t', limit = 2)
            ComputeDevice(parts[0], parts.getOrElse(1) { "" })
        }
        .toList()
}
