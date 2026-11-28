/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.llm

import android.system.Os
import java.io.File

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
            disableVulkanInMainProcess()
            System.loadLibrary("skald_llama")
            android.util.Log.i(TAG, "loaded libskald_llama.so, system: ${nativeSystemInfo()}")
        }.onFailure {
            android.util.Log.e(TAG, "failed to load libskald_llama.so: ${it.message}")
        }.isSuccess
    }

    /**
     * The main process must keep Vulkan out of ggml's backend registry. On
     * devices whose Vulkan driver registers successfully but cannot allocate a
     * model buffer, even a CPU llama.cpp load can enter that broken Vulkan
     * allocator and take down the process. Vulkan remains enabled in the
     * dedicated :llamavk process, where its crash is isolated and its probe
     * decides whether it is usable.
     */
    private fun disableVulkanInMainProcess() {
        if (currentProcessName().endsWith(":llamavk")) return
        runCatching {
            // This gate is read by ggml's backend registry during library load,
            // so it must be set before System.loadLibrary().
            Os.setenv("GGML_DISABLE_VULKAN", "1", true)
        }.onFailure {
            android.util.Log.w(TAG, "Could not disable Vulkan in main process: ${it.message}")
        }
    }

    /** API 26-compatible process name; Application.getProcessName() is newer. */
    private fun currentProcessName(): String = runCatching {
        File("/proc/self/cmdline").inputStream().use { input ->
            input.readBytes().toString(Charsets.UTF_8).substringBefore('\u0000')
        }
    }.getOrDefault("")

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

    /**
     * System One decision: one forward pass over [prompt], then the next-token
     * log-score of each of [labels] (log-sum-exp over its first-token
     * spellings). Nothing is generated. Null on failure. Softmax the result
     * with [com.skald.domain.decision.Decisions.probabilities]. Serialise calls
     * on a handle, exactly as [nativeGenerate] requires.
     *
     * Needs a libskald_llama.so rebuilt with scripts/build-llama.sh; on an
     * older library this throws [UnsatisfiedLinkError], which callers treat as
     * "no decision" and fall back to generation.
     */
    external fun nativeDecide(handle: Long, prompt: String, labels: Array<String>): FloatArray?

    /**
     * Pooled embedding of [text] for the model behind [handle], normalised to
     * unit length. Null when the input failed to encode. Serialise calls on a
     * handle, exactly as [nativeGenerate] requires.
     */
    external fun nativeEmbed(handle: Long, text: String): FloatArray?

    /** Short backend description for logs (e.g. "Vulkan" vs "CPU"). */
    external fun nativeSystemInfo(): String

    /** One "name\tdescription" per registered compute device. */
    external fun nativeBackendInfo(): String

    /** One "name\tdescription\tOK|FAIL|CPU" per device, after a real allocation. */
    external fun nativeProbeBackends(): String

    /** Whether the Vulkan backend registered and passed the allocation probe. */
    fun hasWorkingVulkan(): Boolean = workingAccelerators().any { it.name.startsWith("Vulkan") }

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
/**
 * Devices that passed a real allocation, cached for the process.
 *
 * The probe costs one 64 MB allocation per accelerator and the answer cannot
 * change while the app is running, so it is done once. Anything not proven here
 * is treated as unusable — the safe default, because the failure mode of
 * trusting a broken driver is a native crash rather than a slow path.
 */
private val probeCache = java.util.concurrent.atomic.AtomicReference<List<ComputeDevice>?>(null)
private val registeredCache = java.util.concurrent.atomic.AtomicReference<List<ComputeDevice>?>(null)

/**
 * What [warmUpAccelerators] found, read back by every caller.
 *
 * Neither function below calls [LlamaJni.nativeProbeBackends] or
 * [LlamaJni.nativeBackendInfo] directly any more — both used to, and both are
 * synchronous, so the very first call from anywhere (opening AI settings,
 * loading an embedder, starting a deep scan) ran the real allocation probe on
 * the calling thread, in the main process. On a Vulkan 1.1 Mali GPU that
 * allocation is the exact call that segfaults (see the history around the
 * VK_API_VERSION_1_1 gate in ggml-vulkan.cpp) — so the probe itself had to move
 * into the isolated :llamavk process, not only generation. [warmUpAccelerators]
 * does that once per process lifetime and fills these caches; until it has, a
 * caller here gets an empty list — the same safe "nothing accelerated" answer
 * this app has always given while something is still unproven.
 */
fun LlamaJni.workingAccelerators(): List<ComputeDevice> = probeCache.get().orEmpty()

fun LlamaJni.computeDevices(): List<ComputeDevice> = registeredCache.get().orEmpty()

/**
 * Runs the real hardware probe exactly once per process, inside the isolated
 * process, and caches both results for [workingAccelerators] and
 * [computeDevices] to read synchronously afterwards.
 *
 * Call this once, early (see Application.onCreate) — every other call site
 * stays synchronous and un-suspended, because by the time anything asks
 * "what hardware is there" the answer is normally already sitting in the
 * cache. Safe to call more than once; only the first call does anything.
 */
suspend fun LlamaJni.warmUpAccelerators(context: android.content.Context, prefs: com.skald.data.tts.TtsPreferences) {
    if (probeCache.get() != null) return
    if (!available) {
        probeCache.compareAndSet(null, emptyList())
        registeredCache.compareAndSet(null, emptyList())
        return
    }

    val result = IsolatedVulkanGenerator.get(context, prefs).probeBackends()

    val probed = (result?.probeResult).orEmpty()
        .lineSequence()
        .filter { it.isNotBlank() }
        .mapNotNull { line ->
            val parts = line.split('	')
            if (parts.size < 3 || parts[2] != "OK") return@mapNotNull null
            ComputeDevice(parts[0], parts.getOrElse(1) { "" })
        }
        .toList()
    val registered = (result?.backendInfo).orEmpty()
        .lineSequence()
        .filter { it.isNotBlank() }
        .map { line ->
            val parts = line.split('\t', limit = 2)
            ComputeDevice(parts[0], parts.getOrElse(1) { "" })
        }
        .toList()

    // A crashed or unreachable isolate leaves both caches at their safe empty
    // default rather than retrying on the calling thread — the isolate''s own
    // "do not retry" flag (IsolatedVulkanGenerator.vulkanIsolateFailed) is
    // what governs whether it is worth asking again on a future launch.
    probeCache.compareAndSet(null, probed)
    registeredCache.compareAndSet(null, registered)
}
