/*
 * Skald — audiobook-first eBook reader with on-device neural TTS.
 * Forked from Book's Story, Copyright (C) 2024-2026 Acclorite
 * Copyright (C) 2026 Skald contributors
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.skald.data.llm

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.system.measureTimeMillis

/**
 * Physical-device regression test for the main-process Vulkan quarantine.
 *
 * A Mali Vulkan driver can register successfully yet abort while allocating a
 * GGUF model. That used to crash even a CPU load because the broken Vulkan
 * buffer type remained in ggml's global registry. This test proves that the
 * app process registers CPU only and can load and execute a real GGUF model.
 */
@RunWith(AndroidJUnit4::class)
class LlamaJniProcessIsolationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun cpuEmbeddingLoadsAndExecutesWithoutRegisteredVulkan() {
        assertTrue("llama.cpp native library is unavailable", LlamaJni.available)

        val backends = LlamaJni.nativeBackendInfo()
        assertFalse("Vulkan must not register in the main app process: $backends", backends.contains("Vulkan"))

        val model = context.filesDir.resolve(
            "models/nomic-ai_nomic-embed-text-v1.5-GGUF_nomic-embed-text-v1.5.Q8_0.gguf"
        )
        assumeTrue("Nomic Q8 model is not installed", model.isFile)

        var handle = 0L
        val loadMs = measureTimeMillis {
            handle = LlamaJni.nativeInit(
                modelPath = model.absolutePath,
                nCtx = 512,
                nGpuLayers = 0,
                nThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
                seed = 0
            )
        }
        assertTrue("CPU model load failed", handle != 0L)

        try {
            lateinit var vector: FloatArray
            val embedMs = measureTimeMillis {
                vector = requireNotNull(
                    LlamaJni.nativeEmbed(handle, "search_query: a brave reader finds a hidden city")
                )
            }
            assertTrue("Embedding is empty", vector.isNotEmpty())
            assertTrue("Embedding has no useful values", vector.any { it.isFinite() && it != 0f })
            Log.i(TAG, "CPU GGUF passed: load=${loadMs}ms embed=${embedMs}ms width=${vector.size}")
        } finally {
            LlamaJni.nativeFree(handle)
        }
    }

    @Test
    fun cpuGenerationLoadsAndExecutesWithoutRegisteredVulkan() {
        assertTrue("llama.cpp native library is unavailable", LlamaJni.available)

        val model = context.filesDir.resolve("models/qwen2.5-0.5b-instruct-q4_k_m.gguf")
        assumeTrue("Qwen 0.5B model is not installed", model.isFile)

        var handle = 0L
        val loadMs = measureTimeMillis {
            handle = LlamaJni.nativeInit(
                modelPath = model.absolutePath,
                nCtx = 512,
                nGpuLayers = 0,
                nThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 8),
                seed = 0
            )
        }
        assertTrue("CPU generation model load failed", handle != 0L)

        try {
            lateinit var output: ByteArray
            val generationMs = measureTimeMillis {
                output = LlamaJni.nativeGenerate(
                    handle,
                    "<|im_start|>user\nReply with one word: hello.<|im_end|>\n<|im_start|>assistant\n",
                    8
                )
            }
            assertTrue("Generation returned no output", output.isNotEmpty())
            Log.i(
                TAG,
                "CPU generation passed: load=${loadMs}ms generate8=${generationMs}ms " +
                    "text=${output.toString(Charsets.UTF_8)}"
            )
        } finally {
            LlamaJni.nativeFree(handle)
        }
    }

    private companion object {
        const val TAG = "LlamaIsolationTest"
    }
}
